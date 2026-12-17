package vn.edu.vnu.registration.auth.domain.port;

public interface PasswordVerifier {
    boolean matches(String raw, String hash);
}
