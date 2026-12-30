package com.modhub.config;

import com.modhub.model.ModLoader;
import com.modhub.model.McVersion;
import com.modhub.model.User;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** 初期データ投入。管理者の秘密情報は環境変数で受け取り、ログに出力しない。 */
@Configuration
public class DataInitializer {
    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);
    public static final String ADMIN_USERNAME = "admin";

    @Bean
    public InitializingBean initData(UserRepository users,
                                      McVersionRepository versions,
                                      ModLoaderRepository loaders,
                                      PasswordEncoder encoder, Environment environment,
                                      @Value("${app.admin.password:}") String password,
                                      @Value("${app.admin.reset-password:false}") boolean reset) {
        boolean production = environment.acceptsProfiles(Profiles.of("prod"));
        if ((production || reset || !password.isEmpty()) && !validPassword(password)) {
            throw new IllegalStateException("MODHUB_ADMIN_PASSWORD に16文字以上・UTF-8で72バイト以下の固有のパスワードを設定してください。");
        }
        if (production && (environment.getProperty("spring.datasource.password", "").isBlank()
                || environment.getProperty("spring.datasource.username", "").isBlank())) {
            throw new IllegalStateException("本番データベースの認証情報を設定してください。");
        }
        return () -> {
            User admin = users.findByUsername(ADMIN_USERNAME).orElse(null);
            if (admin == null) {
                // 開発時も固定の初期パスワードは禁止。未設定ならログインできないランダム値で作成。
                users.save(new User(ADMIN_USERNAME,
                        encoder.encode(password.isEmpty() ? UUID.randomUUID().toString() : password),
                        "ROLE_ADMIN"));
                if (password.isEmpty()) {
                    log.warn("開発用管理者を作成しました。利用するには MODHUB_ADMIN_PASSWORD と MODHUB_ADMIN_RESET_PASSWORD=true を設定して再起動してください。");
                } else {
                    log.info("初期管理者を作成しました。");
                }
            } else if (!admin.isAdmin()) {
                throw new IllegalStateException("予約済み管理者アカウントの権限を確認してください。");
            } else if (reset) {
                admin.setPassword(encoder.encode(password));
                users.save(admin);
                log.info("管理者のパスワードを更新しました。リセット用環境変数を解除してください。");
            } else if (production && !encoder.matches(password, admin.getPassword())) {
                // 旧版の固定パスワードを使った既存DBのまま公開されることを防ぐ。
                throw new IllegalStateException("管理者のパスワードが設定と一致しません。公開前に非公開環境でリセットしてください。");
            }
            for (String name : new String[]{"1.20.1", "1.21", "1.21.1"}) {
                if (versions.findByName(name).isEmpty()) versions.save(new McVersion(name));
            }
            for (String name : new String[]{"Forge", "Fabric", "NeoForge", "Quilt"}) {
                if (loaders.findByName(name).isEmpty()) loaders.save(new ModLoader(name));
            }
        };
    }

    static boolean validPassword(String value) {
        return value != null && !value.isBlank() && value.length() >= 16
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
