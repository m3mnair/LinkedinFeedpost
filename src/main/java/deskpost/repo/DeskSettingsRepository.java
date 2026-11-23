package deskpost.repo;

import deskpost.domain.DeskSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeskSettingsRepository extends JpaRepository<DeskSettings, Short> {}
