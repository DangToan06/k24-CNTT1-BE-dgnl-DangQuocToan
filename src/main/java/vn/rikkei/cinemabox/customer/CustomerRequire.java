package vn.rikkei.cinemabox.customer;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerRequire(
        @NotBlank(message = "Bắt buộc và không được rỗng")
        @Size(max = 100, message = "Tối đa 100 ký tự")
        String fullName,

        @NotBlank(message = "Bắt buộc và không được rỗng")
        @Email(message = "Email không đúng định dạng")
        @Size(max = 150, message = "Tối đa 150 ký tự")
        String email,

        @Pattern(regexp = "^(03|05|07|08|09)[0-9]{8}$", message = "Số điện thoại phải có 10 chữ số và bắt đầu bằng 03, 05, 07, 08 hoặc 09")
        String phone,

        @Pattern(regexp = "^(STANDARD|GOLD)$", message = "Chỉ nhận STANDARD hoặc GOLD")
        String memberLevel
) {
}
