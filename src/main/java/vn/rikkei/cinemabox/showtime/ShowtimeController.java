package vn.rikkei.cinemabox.showtime;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/movies")
@RequiredArgsConstructor
public class ShowtimeController {

    private final ShowtimeService showtimeService;

    @GetMapping("/{id}/showtimes")
    public ResponseEntity<ShowtimeResponse> getShowtimeByMovieId(@PathVariable Long id) {
        ShowtimeResponse response = showtimeService.getShowtimeByMovieId(id);
        return ResponseEntity.ok(response);
    }
}
