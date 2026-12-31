package vn.edu.qnu.toolstore.account.dto;

public record PasswordCommand(String current, String newPassword, String confirmation) {

    @Override
    public String toString() {
        return "PasswordCommand[redacted]";
    }
}
