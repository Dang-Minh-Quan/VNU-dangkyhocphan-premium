package vn.edu.vnu.registration.catalog.domain.port;

import vn.edu.vnu.registration.catalog.domain.model.Section;
import vn.edu.vnu.registration.catalog.domain.model.SectionInput;
import vn.edu.vnu.registration.catalog.domain.model.SectionQuery;

import java.util.List;

public interface SectionRepository {
    List<Section> sections(SectionQuery query);
    List<Section> lockSections(List<Long> ids);
    void lockSectionAdmin(long id);
    void upsertSection(long id, SectionInput s);
}
