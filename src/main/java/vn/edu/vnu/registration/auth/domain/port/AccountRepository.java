package vn.edu.vnu.registration.auth.domain.port;

import vn.edu.vnu.registration.auth.domain.model.Account;

import java.util.Optional;

public interface AccountRepository {
    Optional<Account> accountByCode(String code);
    Optional<Account> accountById(long id);
    void lockAccount(long id);
}
