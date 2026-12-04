package com.modhub;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * ModHub アプリケーションのエントリポイント。
 *
 * <p>このクラスが起動の起点となり、{@code com.modhub} パッケージ配下の
 * コンポーネント（コントローラ、サービス、リポジトリ、設定クラスなど）を
 * Spring が自動的にスキャンして組み立てる。</p>
 *
 * <p>{@link EnableScheduling} を付けているのは、夜間クリーンアップなどの
 * {@code @Scheduled} メソッド（例: FileCleanupScheduler）を有効化するため。
 * これがないとスケジュール登録されてもジョブが実行されない。</p>
 */
@SpringBootApplication
@EnableScheduling
public class ModHubApplication {

    /**
     * アプリケーションを起動する。
     *
     * @param args コマンドライン引数（Spring Boot の起動オプションとしてそのまま渡される）
     */
    public static void main(String[] args) {
        SpringApplication.run(ModHubApplication.class, args);
    }
}
