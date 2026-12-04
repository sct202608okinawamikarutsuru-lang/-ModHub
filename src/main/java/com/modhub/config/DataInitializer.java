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
 *
 * <p>アプリケーション起動時に一度だけ実行される。いずれのデータも
 * 「存在しない場合にだけ作成する」冪等な作りにしてあるため、再起動のたびに
 * 実行されても重複登録や既存データの上書きは起きない。管理者アカウントについても、
 * 運用中に変更されたパスワードが起動のたびに初期値へ戻ってしまうことがないよう、
 * この存在チェックが重要になる。</p>
 */
@Configuration
public class DataInitializer {

    private static final Logger log = LoggerFactory.getLogger(DataInitializer.class);

    public static final String ADMIN_USERNAME = "admin";
    public static final String ADMIN_PASSWORD = "admin123";

    /**
     * 初期データ投入を行う CommandLineRunner を登録する。
     *
     * <p>CommandLineRunner は Spring Boot の起動完了直後に一度だけ呼ばれる仕組みで、
     * 依存するリポジトリや PasswordEncoder はこのメソッドの引数として注入される。
     * 実際の投入処理は返却するラムダの中に書かれている。</p>
     *
     * @return 起動時に初期管理者アカウント・MCバージョン・ローダーを投入するランナー
     */
    @Bean
    public CommandLineRunner initData(UserRepository userRepository,
                                      McVersionRepository versionRepository,
                                      ModLoaderRepository loaderRepository,
                                      PasswordEncoder passwordEncoder) {
        return args -> {
            // 初期管理者アカウントを作成する処理。
            // 既に同名ユーザーが存在する場合は何もしない (上記の冪等性の担保)。
            // パスワードは平文のまま保存せず、必ず PasswordEncoder でハッシュ化してから保存する。
            if (userRepository.findByUsername(ADMIN_USERNAME).isEmpty()) {
                User admin = new User(ADMIN_USERNAME,
                        passwordEncoder.encode(ADMIN_PASSWORD), "ROLE_ADMIN");
                userRepository.save(admin);
                log.warn("初期管理者アカウントを作成しました。username={} password={} (初回ログイン後にパスワードを変更してください)",
                        ADMIN_USERNAME, ADMIN_PASSWORD);
            }
            // MCバージョンのマスタデータ。投稿フォームの選択肢として使うため、起動時に揃えておく。
            // 管理者・バージョン・ローダーとも、名前で検索して未登録のものだけを追加する。
            for (String name : new String[]{"1.20.1", "1.21", "1.21.1"}) {
                if (versionRepository.findByName(name).isEmpty()) {
                    versionRepository.save(new McVersion(name));
                }
            }
            // Modローダーのマスタデータ。同様に未登録のものだけを追加する。
            for (String name : new String[]{"Forge", "Fabric", "NeoForge", "Quilt"}) {
                if (loaderRepository.findByName(name).isEmpty()) {
                    loaderRepository.save(new ModLoader(name));
                }
            }
            log.info("初期データを投入しました (管理者・MCバージョン・ローダー)");
        };
    }
}
