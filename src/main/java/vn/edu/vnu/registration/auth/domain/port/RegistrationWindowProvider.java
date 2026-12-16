package vn.edu.vnu.registration.auth.domain.port;

import vn.edu.vnu.registration.auth.domain.model.RegistrationWindow;

import java.util.Optional;

public interface RegistrationWindowProvider {
    Optional<RegistrationWindow> currentWindow();
}
