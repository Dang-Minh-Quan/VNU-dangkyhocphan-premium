package vn.edu.vnu.registration.registration.domain.port;

import vn.edu.vnu.registration.registration.domain.model.SavedResponse;
import vn.edu.vnu.registration.shared.common.Outcome;

public interface IdempotencyRepository {
    boolean claimKey(long studentId, String key, String hash);
    SavedResponse lockKey(long studentId, String key);
    Object completeKey(long studentId, String key, Outcome outcome);
}
