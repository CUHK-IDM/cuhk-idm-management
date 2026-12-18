package com.shimi.gogoscrum.delivery;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import org.springframework.boot.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Startup implements ApplicationRunner {
  private final Delivery d;
  private final PasswordEncoder encoder;

  public Startup(Delivery d, PasswordEncoder encoder) {
    this.d = d;
    this.encoder = encoder;
  }

  @org.springframework.context.annotation.Bean
  public static org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer
      stringIds() {
    return builder ->
        builder.serializerByType(
            java.math.BigInteger.class,
            com.fasterxml.jackson.databind.ser.std.ToStringSerializer.instance);
  }

  @org.springframework.transaction.annotation.Transactional
  public void run(ApplicationArguments args) {
    if (d.count("SELECT COUNT(*) FROM user") == 0) {
      String pass = System.getenv("BOOTSTRAP_PASSWORD");
      if (pass == null || pass.length() < 12)
        throw new IllegalStateException("首次启动需提供 BOOTSTRAP_PASSWORD（至少 12 位）");
      d.db.update(
          "INSERT INTO user(id,username,nickname,password,admin,must_change_password)"
              + " VALUES(?,'deliveryadmin','系统管理员',?,1,1)",
          SnowflakeIdGenerator.nextId(),
          encoder.encode(pass));
    }
    d.upgrade();
  }
}
