package deskpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DatabaseUrlsTest {

  @Test
  void parsesPostgresUrl() {
    DatabaseUrls.Spec spec = DatabaseUrls.parse(
        "postgresql://desk:p%40ss+word@db.internal:6543/deskpost?sslmode=require");
    assertEquals("jdbc:postgresql://db.internal:6543/deskpost?sslmode=require", spec.jdbcUrl());
    assertEquals("desk", spec.username());
    assertEquals("p@ss+word", spec.password());
  }

  @Test
  void keepsJdbcUrlWithoutInventingAUser() {
    DatabaseUrls.Spec spec = DatabaseUrls.parse("jdbc:postgresql://localhost:5432/deskpost");
    assertEquals("jdbc:postgresql://localhost:5432/deskpost", spec.jdbcUrl());
    assertNull(spec.username());
  }

  @Test
  void rejectsOtherSchemes() {
    assertThrows(IllegalArgumentException.class, () -> DatabaseUrls.parse("mysql://localhost/deskpost"));
  }
}
