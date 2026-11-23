package deskpost.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
class ReadyNote implements ApplicationRunner {

  private final CaptureLog journal;
  private final ReleaseCatalog releases;

  ReadyNote(CaptureLog journal, ReleaseCatalog releases) {
    this.journal = journal;
    this.releases = releases;
  }

  @Override
  public void run(ApplicationArguments args) {
    journal.event("LinkedinFeedpost " + releases.version() + " is ready. Click Start capture.");
  }
}
