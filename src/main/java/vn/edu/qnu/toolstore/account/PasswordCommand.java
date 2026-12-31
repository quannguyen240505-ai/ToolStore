package vn.edu.qnu.toolstore.account;

record PasswordCommand(String current, String newPassword, String confirmation) {

    @Override
    public String toString() {
        return "PasswordCommand[redacted]";
    }
}
