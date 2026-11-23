package com.modhub.config;

import com.modhub.model.ModLoader;
import com.modhub.model.McVersion;
import com.modhub.model.User;
import com.modhub.repository.ModLoaderRepository;
import com.modhub.repository.McVersionRepository;
import com.modhub.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 初期データ投入。
 * - 管理者アカウント (username: admin / password: admin123、BCrypt でハッシュ化)
 * - MCバージョン (1.20.1 / 1.21 / 1.21.1)
 * - ローダー (Forge / Fabric / NeoForge / Quilt)
 */
@Configuration
public class DataInitializer {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "admin123";

    @Bean
    public CommandLineRunner initData(UserRepository userRepository,
                                      McVersionRepository versionRepository,
                                      ModLoaderRepository loaderRepository,
                                      PasswordEncoder passwordEncoder) {
        return args -> {
            if (userRepository.findByUsername(ADMIN_USERNAME).isEmpty()) {
                User admin = new User(ADMIN_USERNAME,
                        passwordEncoder.encode(ADMIN_PASSWORD), "ROLE_ADMIN");
                userRepository.save(admin);
                log.warn("初期管理者アカウントを作成しました。username={} password={} (初回ログイン後にパスワードを変更してください)",
                        ADMIN_USERNAME, ADMIN_PASSWORD);
            }
            for (String name : new String[]{"1.20.1", "1.21", "1.21.1"}) {
                if (versionRepository.findByName(name).isEmpty()) {
                    versionRepository.save(new McVersion(name));
                }
            }
            for (String name : new String[]{"Forge", "Fabric", "NeoForge", "Quilt"}) {
                if (loaderRepository.findByName(name).isEmpty()) {
                    loaderRepository.save(new ModLoader(name));
                }
            }
            log.info("初期データを投入しました (管理者・MCバージョン・ローダー)");
        };
    }
}
