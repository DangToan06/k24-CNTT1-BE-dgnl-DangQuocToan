package vn.rikkei.cinemabox.showtime;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

@Service
@RequiredArgsConstructor
public class ShowtimeService {

    private final ShowtimeRepository showtimeRepository;

    @Transactional(readOnly = true)
    public ShowtimeResponse getShowtimeByMovieId(Long movieId) {
        Showtime showtime = showtimeRepository.findById(movieId)
                .orElseThrow(() -> new ResourceNotFoundException("Showtime not found for movie ID: " + movieId));


        return ShowtimeResponse.builder()
                .id(showtime.getId())
                .roomName(showtime.getRoom().getName())
                .startTime(showtime.getStartTime())
                .price(showtime.getPrice())
                .availableSeats(showtime.getAvailableSeats())
                .build();
    }

}
