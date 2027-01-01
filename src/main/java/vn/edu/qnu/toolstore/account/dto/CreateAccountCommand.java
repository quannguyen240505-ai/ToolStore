package vn.edu.qnu.toolstore.account.dto;

import org.salespointframework.useraccount.Role;

public record CreateAccountCommand(String username, String fullName, String email, String phone, Role role) {
}
