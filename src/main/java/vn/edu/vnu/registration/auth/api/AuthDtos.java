package vn.edu.vnu.registration.auth.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import vn.edu.vnu.registration.auth.domain.model.Role;

public final class AuthDtos {
    private AuthDtos() {}

    public record LoginRequest(
            @NotBlank @Size(max = 20) String code,
            @NotBlank @Size(max = 72) String password
    ) {}

    public record MeResponse(
            long id,
            String code,
            String fullName,
            Role role,
            Integer creditLimit
    ) {}
}
