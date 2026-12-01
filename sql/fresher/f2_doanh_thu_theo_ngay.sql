-- F2. Doanh thu theo ngày chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;

SELECT DATE(s.start_time) AS ngay, COUNT(b.id) AS so_luot_dat,
       SUM(b.total_amount) AS doanh_thu
FROM showtimes s
JOIN bookings b ON s.id = b.showtime_id
WHERE b.status = 'CONFIRMED'
GROUP BY DATE(s.start_time)
ORDER BY ngay ASC;