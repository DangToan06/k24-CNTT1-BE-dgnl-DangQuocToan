package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.movie.Movie;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.Room;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createTestShowtime(long price, int availableSeats) {
        Movie movie = movieRepository.findById(1L).orElseThrow();
        Room room = roomRepository.findById(1L).orElseThrow();
        Showtime showtime = new Showtime();
        showtime.setMovie(movie);
        showtime.setRoom(room);
        showtime.setStartTime(LocalDateTime.of(2026, 12, 20, 19, 0));
        showtime.setPrice(price);
        showtime.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(showtime);
    }

    private List<Booking> findBookingsByShowtime(Long showtimeId) {
        return bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(showtimeId))
                .toList();
    }

    @Test
    void datVeThanhCongStandardVaGoldGiamGiaLamTronXuong() throws Exception {
        // Giá lẻ 1001 đồng để kiểm tra làm tròn xuống khi giảm 5% cho khách GOLD: floor(1001 * 0.95) = 950
        Showtime showtime = createTestShowtime(1001L, 10);

        // Customer 2 là STANDARD
        String standardBody = """
                {"customerId": 2, "showtimeId": %d, "quantity": 2}
                """.formatted(showtime.getId());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(standardBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(showtime.getId()))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(2002))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty())
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        // Customer 1 là GOLD
        String goldBody = """
                {"customerId": 1, "showtimeId": %d, "quantity": 1}
                """.formatted(showtime.getId());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(goldBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.totalAmount").value(950))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(updated.getAvailableSeats()).isEqualTo(7);
    }

    @Test
    void kiemTraValidationNotFoundVaHetGhe() throws Exception {
        Showtime showtime = createTestShowtime(80_000L, 2);

        // Thiếu trường -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        // quantity = 0 và quantity = 6 -> 400 VALIDATION_FAILED
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 0}
                                """.formatted(showtime.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 6}
                                """.formatted(showtime.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        // Khách không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 99999, "showtimeId": %d, "quantity": 1}
                                """.formatted(showtime.getId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Suất chiếu không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 2, \"showtimeId\": 99999, \"quantity\": 1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        // Đặt 3 vé khi chỉ còn 2 ghế -> 409 NOT_ENOUGH_SEATS, dữ liệu không đổi
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 3}
                                """.formatted(showtime.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(2);
        assertThat(findBookingsByShowtime(showtime.getId())).isEmpty();
    }

    @Test
    void thanhToanBiTuChoiThiHoanTacDuLieu() throws Exception {
        // 300.000 * 4 = 1.200.000 > 1.000.000 -> FakePaymentGateway từ chối
        Showtime showtime = createTestShowtime(300_000L, 10);

        String body = """
                {"customerId": 2, "showtimeId": %d, "quantity": 4}
                """.formatted(showtime.getId());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(after.getAvailableSeats()).isEqualTo(10);
        assertThat(findBookingsByShowtime(showtime.getId())).isEmpty();
    }

    @Test
    void huyVeConfirmedTraGheVaChanHuyLai() throws Exception {
        Showtime showtime = createTestShowtime(80_000L, 10);

        String body = """
                {"customerId": 2, "showtimeId": %d, "quantity": 3}
                """.formatted(showtime.getId());

        MvcResult createResult = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();

        JsonNode createdJson = objectMapper.readTree(createResult.getResponse().getContentAsString());
        long bookingId = createdJson.get("id").asLong();
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(7);

        // Huỷ lần 1 -> 200 CANCELLED, hoàn 3 ghế
        mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.quantity").value(3));

        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(10);

        // Huỷ lần 2 -> 409 INVALID_STATE, không cộng thừa ghế
        mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(10);

        // Huỷ vé không tồn tại -> 404 NOT_FOUND
        mvc.perform(post("/api/bookings/999999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void rangBuocDbKhongChoPhepAvailableSeatsAm() {
        Showtime showtime = createTestShowtime(80_000L, 5);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(5);
    }

    @Test
    void datVeDongThoiKhongBanVuotSoGhe() throws Exception {
        int initialSeats = 8;
        int totalThreads = 20;
        Showtime showtime = createTestShowtime(80_000L, initialSeats);

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        String body = """
                {"customerId": 2, "showtimeId": %d, "quantity": 1}
                """.formatted(showtime.getId());

        for (int i = 0; i < totalThreads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();

        long createdCount = statuses.stream().filter(s -> s == 201).count();
        long conflictCount = statuses.stream().filter(s -> s == 409).count();

        assertThat(createdCount).isEqualTo(initialSeats);
        assertThat(conflictCount).isEqualTo(totalThreads - initialSeats);

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        List<Booking> confirmedBookings = findBookingsByShowtime(showtime.getId()).stream()
                .filter(b -> "CONFIRMED".equals(b.getStatus()))
                .toList();
        int soldSeats = confirmedBookings.stream().mapToInt(Booking::getQuantity).sum();

        assertThat(after.getAvailableSeats()).isEqualTo(0);
        assertThat(after.getAvailableSeats() + soldSeats).isEqualTo(initialSeats);
        assertThat(confirmedBookings).hasSize(initialSeats);
        assertThat(confirmedBookings).allSatisfy(b -> assertThat(b.getPaymentRef()).isNotBlank());
    }

    @Test
    void datVeDongThoiLanThanhToanThatBaiVanDungMaVaDuLieu() throws Exception {
        int initialSeats = 10;
        Showtime showtime = createTestShowtime(250_000L, initialSeats);

        int validThreads = 4;   // Mỗi request 2 vé = 500.000đ <= 1.000.000đ (tổng 8 ghế <= 10) -> phải thành công
        int failingThreads = 5; // Mỗi request 5 vé = 1.250.000đ > 1.000.000đ -> bị từ chối (402 hoặc 409)
        int totalThreads = validThreads + failingThreads;

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> validStatuses = Collections.synchronizedList(new ArrayList<>());
        List<Integer> failingStatuses = Collections.synchronizedList(new ArrayList<>());
        List<Future<?>> futures = new ArrayList<>();

        String validBody = """
                {"customerId": 2, "showtimeId": %d, "quantity": 2}
                """.formatted(showtime.getId());
        String failingBody = """
                {"customerId": 2, "showtimeId": %d, "quantity": 5}
                """.formatted(showtime.getId());

        for (int i = 0; i < validThreads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                int status = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validBody))
                        .andReturn().getResponse().getStatus();
                validStatuses.add(status);
                return null;
            }));
        }

        for (int i = 0; i < failingThreads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                int status = mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(failingBody))
                        .andReturn().getResponse().getStatus();
                failingStatuses.add(status);
                return null;
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        for (Future<?> future : futures) {
            future.get(15, TimeUnit.SECONDS);
        }
        pool.shutdown();

        // Tất cả 4 request hợp lệ (tổng 8 ghế <= 10) đều phải đặt được 201, không bị 409 oan
        assertThat(validStatuses).containsExactlyInAnyOrder(201, 201, 201, 201);
        // Các request vượt hạn mức chỉ có thể nhận 402 PAYMENT_FAILED (hoặc 409 NOT_ENOUGH_SEATS nếu ghế còn < 5)
        assertThat(failingStatuses).hasSize(failingThreads)
                .allSatisfy(code -> assertThat(code).isIn(402, 409));

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        List<Booking> confirmedBookings = findBookingsByShowtime(showtime.getId()).stream()
                .filter(b -> "CONFIRMED".equals(b.getStatus()))
                .toList();
        int soldSeats = confirmedBookings.stream().mapToInt(Booking::getQuantity).sum();

        assertThat(soldSeats).isEqualTo(8);
        assertThat(after.getAvailableSeats()).isEqualTo(2);
        assertThat(after.getAvailableSeats() + soldSeats).isEqualTo(initialSeats);
        assertThat(confirmedBookings).allSatisfy(b -> assertThat(b.getPaymentRef()).isNotBlank());
    }

    @Test
    void huyVeDongThoiChiHoanGheMotLan() throws Exception {
        Showtime showtime = createTestShowtime(80_000L, 10);
        String body = """
                {"customerId": 2, "showtimeId": %d, "quantity": 3}
                """.formatted(showtime.getId());

        MvcResult createResult = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        long bookingId = objectMapper.readTree(createResult.getResponse().getContentAsString()).get("id").asLong();

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                        .andReturn().getResponse().getStatus();
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> future : futures) {
            statuses.add(future.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 409).count()).isEqualTo(threads - 1);
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(10);
    }
}
