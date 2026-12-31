package vn.edu.qnu.toolstore.account.dto;

public record CreateOwnerCommand(String username, String fullName, String email, String phone, String password) {

    @Override
    public String toString() {
        return "CreateOwnerCommand[redacted]";
    }
}
