package deskpost.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "saved_links")
public class SavedLink {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(nullable = false, unique = true, length = 800)
  private String postUrl;

  @Column(nullable = false)
  private Instant copiedAt;

  @Column(nullable = false)
  private boolean snapshotReady;

  public Long getId() {
    return id;
  }

  public String getPostUrl() {
    return postUrl;
  }

  public void setPostUrl(String postUrl) {
    this.postUrl = postUrl;
  }

  public Instant getCopiedAt() {
    return copiedAt;
  }

  public void setCopiedAt(Instant copiedAt) {
    this.copiedAt = copiedAt;
  }

  public boolean isSnapshotReady() {
    return snapshotReady;
  }

  public void setSnapshotReady(boolean snapshotReady) {
    this.snapshotReady = snapshotReady;
  }
}
