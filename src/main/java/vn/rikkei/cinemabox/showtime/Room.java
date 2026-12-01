package vn.rikkei.cinemabox.showtime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;

@Getter
@Entity
@Table(name = "rooms")
public class Room {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50, unique = true)
    private String name;

    @Column(name = "total_seats", nullable = false)
    private Integer totalSeats;

    public void setId(Long id) { this.id = id; }

    public void setName(String name) { this.name = name; }

    public void setTotalSeats(Integer totalSeats) { this.totalSeats = totalSeats; }
}
