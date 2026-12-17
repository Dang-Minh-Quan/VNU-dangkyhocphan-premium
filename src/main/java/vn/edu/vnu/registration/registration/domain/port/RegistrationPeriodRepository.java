package vn.edu.vnu.registration.registration.domain.port;

import vn.edu.vnu.registration.registration.domain.model.RegistrationPeriod;

import java.util.Optional;

public interface RegistrationPeriodRepository {
    Optional<RegistrationPeriod> currentPeriod();
    void upsertPeriod(RegistrationPeriod p);
    void ping();
}
