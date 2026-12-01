package vn.rikkei.cinemabox.showtime;

import lombok.*;

import java.time.LocalDateTime;

@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
@Builder
public class ShowtimeResponse {
    private Long id;
    private String roomName;
    private LocalDateTime startTime;
    private Long price;
    private Integer availableSeats;
}
