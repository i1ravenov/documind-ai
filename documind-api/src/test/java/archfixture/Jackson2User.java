package archfixture;

import com.fasterxml.jackson.databind.ObjectMapper;

/** Deliberate violation, outside ai.documind, used to prove the Jackson rule detects Jackson 2. */
public class Jackson2User {
  public String write(Object value) throws Exception {
    return new ObjectMapper().writeValueAsString(value);
  }
}
