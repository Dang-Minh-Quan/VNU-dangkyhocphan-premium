package vn.edu.vnu.registration.auth.domain.port;

import vn.edu.vnu.registration.auth.domain.model.Identity;
import vn.edu.vnu.registration.auth.domain.model.Token;

public interface TokenGateway {
    Token issue(Identity identity);
    Identity verify(String bearerToken);
}
