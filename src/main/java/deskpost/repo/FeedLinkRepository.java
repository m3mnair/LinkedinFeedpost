package deskpost.repo;

import deskpost.domain.FeedLink;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedLinkRepository extends JpaRepository<FeedLink, Long> {

  List<FeedLink> findAllByOrderByCopiedAtDesc();

  boolean existsByPostUrl(String postUrl);

  Optional<FeedLink> findByPostUrl(String postUrl);

  List<FeedLink> findByIdInOrderByCopiedAtDesc(List<Long> ids);
}
