package deskpost.repo;

import deskpost.domain.SavedLink;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SavedLinkRepository extends JpaRepository<SavedLink, Long> {

  List<SavedLink> findAllByOrderByCopiedAtDesc();

  Optional<SavedLink> findByPostUrl(String postUrl);

  List<SavedLink> findByIdInOrderByCopiedAtDesc(List<Long> ids);
}
