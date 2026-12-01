package vn.rikkei.cinemabox.booking;

import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {

    private static final int LOCK_STRIPES = 128;

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ReentrantLock[] showtimeLocks;

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway,
            TransactionTemplate transactionTemplate) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = transactionTemplate;
        this.showtimeLocks = new ReentrantLock[LOCK_STRIPES];
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.showtimeLocks[i] = new ReentrantLock();
        }
    }

    /**
     * Đặt vé an toàn khi đồng thời: giữ khoá theo suất chiếu ở JVM trước khi mở transaction DB
     * để tránh nghẽn connection pool khi gọi PaymentGateway, đồng thời giữ PESSIMISTIC_WRITE trong DB.
     */
    public BookingResponse createBooking(BookingRequest request) {
        ReentrantLock lock = showtimeLocks[(int) Math.floorMod(request.showtimeId(), LOCK_STRIPES)];
        lock.lock();
        try {
            return transactionTemplate.execute(status -> doCreateBooking(request));
        } finally {
            lock.unlock();
        }
    }

    private BookingResponse doCreateBooking(BookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy khách hàng id=" + request.customerId()));

        Showtime showtime = showtimeRepository.findByIdWithLock(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + request.showtimeId()));

        int availableSeats = showtime.getAvailableSeats();
        if (availableSeats < request.quantity()) {
            throw new NotEnoughSeatsException(
                    "Suất chiếu id=" + showtime.getId() + " không còn đủ ghế (còn "
                            + availableSeats + ", yêu cầu " + request.quantity() + ")");
        }

        long baseAmount = Math.multiplyExact(showtime.getPrice(), (long) request.quantity());
        long totalAmount = "GOLD".equalsIgnoreCase(customer.getMemberLevel())
                ? (baseAmount * 95L) / 100L
                : baseAmount;

        // Trừ ghế trong transaction trước khi gọi cổng thanh toán; nếu ném PaymentFailedException sẽ rollback toàn bộ.
        showtime.setAvailableSeats(availableSeats - request.quantity());
        showtimeRepository.saveAndFlush(showtime);

        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(request.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus("CONFIRMED");
        booking.setPaymentRef(paymentRef);

        Booking saved = bookingRepository.saveAndFlush(booking);
        return BookingResponse.from(saved);
    }

    /**
     * Huỷ vé CONFIRMED và hoàn trả số ghế về suất chiếu.
     */
    @Transactional
    public BookingResponse cancelBooking(Long id) {
        Booking booking = bookingRepository.findByIdWithLock(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy đơn đặt vé id=" + id));

        if (!"CONFIRMED".equals(booking.getStatus())) {
            throw new InvalidBookingStateException(
                    "Chỉ có thể huỷ vé ở trạng thái CONFIRMED (trạng thái hiện tại: " + booking.getStatus() + ")");
        }

        Showtime showtime = showtimeRepository.findByIdWithLock(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Không tìm thấy suất chiếu id=" + booking.getShowtime().getId()));

        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
        booking.setStatus("CANCELLED");

        showtimeRepository.save(showtime);
        Booking saved = bookingRepository.saveAndFlush(booking);
        return BookingResponse.from(saved);
    }
}
