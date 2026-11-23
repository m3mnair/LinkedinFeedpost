package deskpost.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "deskpost")
public class DeskpostProperties {

  /** Optional fixed local key. When empty, the app generates one under data/local-token. */
  private String token = "";

  /** When false, snapshots stay off and the on-screen preview is the only preview. */
  private boolean browser = true;

  /** Release number. Maven writes this from the project version. */
  private String version = "";

  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }

  public boolean isBrowser() {
    return browser;
  }

  public void setBrowser(boolean browser) {
    this.browser = browser;
  }

  public String getVersion() {
    return version;
  }

  public void setVersion(String version) {
    this.version = version;
  }
}
