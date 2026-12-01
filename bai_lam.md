# Bài làm CinemaBox – Database + Backend

Họ tên: Đặng Quốc Toàn
Mã sinh viên: B24DTCN161
Lớp: k24-cntt1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1 - [x] I2 - [x] I3 - [x] Endpoint GET /api/movies/{id}/showtimes
- [x] F1 - [x] F2 - [x] F3 - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Kết hợp 3 lớp bảo vệ trong `BookingService`, repository và `schema.sql`:

1. **Khoá theo suất chiếu ở tầng ứng dụng (`ReentrantLock[]` phân mảnh 128 dải theo `showtimeId`) trước khi mở transaction DB**: đảm bảo các request đặt cùng một suất chiếu được tuần tự hoá bên ngoài transaction, không giữ connection HikariCP/khoá hàng DB trong lúc chờ ~80 ms ở `FakePaymentGateway.charge(...)`, đồng thời tránh tình trạng request thanh toán lỗi tạm giữ mất ghế khiến request hợp lệ đến cùng lúc bị trả về `409 NOT_ENOUGH_SEATS` oan. Các suất chiếu khác nhau vẫn chạy song song bình thường.
2. **Khoá bi quan ở tầng DB (`SELECT ... FOR UPDATE` qua `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `ShowtimeRepository.findByIdWithLock` và `BookingRepository.findByIdWithLock`)**: bảo vệ tính nhất quán tuyệt đối giữa luồng đặt vé (`createBooking`) và luồng huỷ vé (`cancelBooking`) hoặc các truy vấn cập nhật đồng thời khác.
3. **Ràng buộc `CHECK (available_seats >= 0)` (`chk_showtimes_available_seats_non_negative`) trong `schema.sql`**: chốt chặn cuối cùng ở CSDL để `available_seats` không bao giờ xuống âm.

**Đã kiểm chứng bằng**:

- `BookingApiTest.datVeDongThoiKhongBanVuotSoGhe`: 20 luồng đồng thời đặt 1 vé vào suất 8 ghế → đúng 8 request trả `201`, 12 request trả `409 NOT_ENOUGH_SEATS`, `available_seats == 0`, tổng vé `CONFIRMED` đúng bằng 8 và mọi vé đều có `paymentRef`.
- `BookingApiTest.datVeDongThoiLanThanhToanThatBaiVanDungMaVaDuLieu`: 4 luồng hợp lệ (mỗi luồng 2 vé) chạy cùng 5 luồng vượt hạn mức thanh toán (mỗi luồng 5 vé) vào suất 10 ghế → cả 4 luồng hợp lệ đều trả `201`, các luồng lỗi chỉ trả `402` hoặc `409`, `available_seats == 2`.
- `BookingApiTest.rangBuocDbKhongChoPhepAvailableSeatsAm`: cập nhật trực tiếp `available_seats = -1` qua SQL bị H2 ném `DataIntegrityViolationException`.

### Cách bạn hoàn tác khi thanh toán lỗi

`BookingService.createBooking` chạy phần nghiệp vụ bên trong `TransactionTemplate.execute(...)`. Sau khi kiểm tra đủ ghế và tính `totalAmount`, hệ thống trừ `availableSeats` trên `Showtime` rồi gọi `showtimeRepository.saveAndFlush(showtime)`, sau đó mới gọi `paymentGateway.charge(customerId, totalAmount)`. Nếu `FakePaymentGateway` ném `PaymentFailedException` (kế thừa `RuntimeException`), `TransactionTemplate` tự động **rollback** toàn bộ transaction (khôi phục lại `available_seats` ban đầu và không có bản ghi `Booking` nào được lưu). `GlobalExceptionHandler` bắt `PaymentFailedException` và trả về HTTP `402 PAYMENT_FAILED` đúng chuẩn `ApiError`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp `vn.rikkei.cinemabox.BookingApiTest` (`src/test/java/vn/rikkei/cinemabox/BookingApiTest.java`, 8 test):

1. `datVeThanhCongStandardVaGoldGiamGiaLamTronXuong`: kiểm tra đặt vé thành công (`201`), khách `STANDARD` trả đủ giá, khách `GOLD` được giảm 5% làm tròn xuống tới đồng (`1001 -> 950`), `status = CONFIRMED`, có `paymentRef`, `createdAt`, và trừ đúng `available_seats`.
2. `kiemTraValidationNotFoundVaHetGhe`: kiểm tra thiếu trường hoặc `quantity` ngoài `[1..5]` trả `400 VALIDATION_FAILED`; khách hoặc suất chiếu không tồn tại trả `404 NOT_FOUND`; đặt vượt số ghế còn lại trả `409 NOT_ENOUGH_SEATS` và giữ nguyên dữ liệu.
3. `thanhToanBiTuChoiThiHoanTacDuLieu`: kiểm tra khi `totalAmount > 1.000.000` bị `FakePaymentGateway` từ chối, API trả `402 PAYMENT_FAILED`, `available_seats` được hoàn tác về giá trị ban đầu và không có `Booking` nào được tạo.
4. `huyVeConfirmedTraGheVaChanHuyLai`: kiểm tra `POST /api/bookings/{id}/cancel` huỷ vé `CONFIRMED` thành `CANCELLED` (`200`), cộng trả ghế về suất chiếu; huỷ lại vé đã huỷ trả `409 INVALID_STATE`; huỷ id không tồn tại trả `404 NOT_FOUND`.
5. `rangBuocDbKhongChoPhepAvailableSeatsAm`: kiểm tra ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql` chặn được câu lệnh SQL cập nhật `available_seats = -1`.
6. `datVeDongThoiKhongBanVuotSoGhe`: 20 luồng đồng thời đặt 1 vé vào suất có 8 ghế, kiểm tra không bán vượt số ghế, không âm và tổng `available_seats + tổng vé CONFIRMED == 8`.
7. `datVeDongThoiLanThanhToanThatBaiVanDungMaVaDuLieu`: chạy đồng thời luồng đặt vé hợp lệ lẫn luồng vượt hạn mức thanh toán, kiểm tra tất cả request hợp lệ vẫn trả `201` (không bị `409` oan), các luồng lỗi trả `402`/`409` và dữ liệu cuối khớp hoàn toàn.
8. `huyVeDongThoiChiHoanGheMotLan`: 10 luồng đồng thời gọi huỷ cùng một vé `CONFIRMED`, kiểm tra chỉ đúng 1 luồng trả `200`, 9 luồng còn lại trả `409 INVALID_STATE` và số ghế chỉ được hoàn trả đúng 1 lần.

### Nhật ký dùng AI

| #   | Bạn hỏi AI điều gì                                                                                                                  | AI gợi ý gì                                                                                                                                                                                                                                                                  | Bạn giữ / sửa / bỏ, vì sao                                                                                                                                                                                                                                                                                                                                                                         |
| --- | ----------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| 1   | Cách thiết kế API đặt vé `POST /api/bookings`, kiểm tra hợp lệ, tính giảm giá GOLD 5% làm tròn xuống và xử lý các mã lỗi `ApiError` | Tạo `BookingRequest`, `BookingResponse`, custom exception (`NotEnoughSeatsException`, `InvalidBookingStateException`) và ánh xạ trong `GlobalExceptionHandler` (`400 VALIDATION_FAILED`, `404 NOT_FOUND`, `409 NOT_ENOUGH_SEATS`, `409 INVALID_STATE`, `402 PAYMENT_FAILED`) | **Giữ và sửa công thức tính giảm giá**: dùng `(baseAmount * 95L) / 100L` thay vì `baseAmount - (baseAmount * 5L / 100L)` để đảm bảo làm tròn xuống `totalAmount` khi có số lẻ. Đã kiểm chứng qua `datVeThanhCongStandardVaGoldGiamGiaLamTronXuong` với giá `1001` cho ra `950`.                                                                                                                    |
| 2   | Cách chống bán vượt số ghế khi nhiều request đặt vé đồng thời, kể cả khi lẫn request bị `FakePaymentGateway` (delay ~80 ms) từ chối | Gợi ý 2 phương án: (a) tách giữ ghế + thanh toán ngoài transaction; (b) dùng khoá theo `showtimeId` (`ReentrantLock[]`) ngoài `TransactionTemplate` kết hợp `PESSIMISTIC_WRITE` và `CHECK (available_seats >= 0)`                                                            | **Bỏ phương án (a), chọn phương án (b)**: phương án (a) làm request hợp lệ đến trong lúc request lỗi đang ngủ 80 ms dễ bị `409 NOT_ENOUGH_SEATS` oan. Phương án (b) giữ tuần tự theo từng suất chiếu ngoài connection pool và dùng transaction rollback khi thanh toán lỗi. Đã kiểm chứng bằng `datVeDongThoiKhongBanVuotSoGhe` (20 luồng) và `datVeDongThoiLanThanhToanThatBaiVanDungMaVaDuLieu`. |
| 3   | Viết test JUnit 5 cho phần nâng cao (`cancel`, DB constraint, concurrency) mà không làm ảnh hưởng dữ liệu seed hoặc test mẫu        | Tạo lớp `BookingApiTest` riêng biệt (không sửa `TuKiemTraTest`), tự tạo `Showtime` riêng cho từng test bằng repository và chạy `ExecutorService` + `CountDownLatch`                                                                                                          | **Giữ và bổ sung thêm test huỷ vé đồng thời**: ngoài 7 test cơ bản và đặt vé đồng thời, bổ sung thêm `huyVeDongThoiChiHoanGheMotLan` để kiểm chứng `PESSIMISTIC_WRITE` trên `BookingRepository.findByIdWithLock`. Toàn bộ 10/10 test (8 ở `BookingApiTest`, 2 ở `TuKiemTraTest`) chạy xanh với `.\gradlew.bat test`.                                                                               |
