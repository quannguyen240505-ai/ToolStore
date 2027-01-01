package vn.edu.qnu.toolstore.account.dto;

import jakarta.validation.constraints.Email;

public record UpdateAccountCommand(String fullName, @Email String email, String phone) {
}
