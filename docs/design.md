# Minecraft MOD Hub 詳細設計書 (v2.2 - Spring Boot 堅牢化版)

## 1. 技術スタックとアーキテクチャ

* **バックエンド**: Java 21, Spring Boot 3.x, Spring Web MVC
* **データアクセス**: Spring Data JPA (Hibernate)
* **セキュリティ**: Spring Security
* **バッチ処理**: Spring Task (`@EnableScheduling`, `@Scheduled`)
* **テンプレートエンジン**: Thymeleaf
* **データベース**: MySQL（本番）/ H2 Database（開発時のみ）
* **ビルドツール**: Maven (`pom.xml`)

## 2. データベース設計 (JPA Entity / テーブル構造)

* **User (`users`)**: `id` BIGINT AUTO_INCREMENT PRIMARY KEY, `username` VARCHAR(50) NOT NULL UNIQUE, `password` VARCHAR(60) NOT NULL (BCryptハッシュ), `role` VARCHAR(20) NOT NULL (ROLE_USER/ROLE_ADMIN), `created_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
* **McVersion (`mc_versions`)**: `id` BIGINT AUTO_INCREMENT PRIMARY KEY, `name` VARCHAR(50) NOT NULL UNIQUE
* **ModLoader (`mod_loaders`)**: `id` BIGINT AUTO_INCREMENT PRIMARY KEY, `name` VARCHAR(50) NOT NULL UNIQUE
* **Mod (`mods`)**: `id` BIGINT AUTO_INCREMENT PRIMARY KEY, `user_id` BIGINT NOT NULL (ManyToOne, FK → `users.id`), `title` VARCHAR(200) NOT NULL, `description` TEXT, `version_id` BIGINT (ManyToOne, FK → `mc_versions.id`), `loader_id` BIGINT (ManyToOne, FK → `mod_loaders.id`), `file_name` VARCHAR(255), `stored_file_name` VARCHAR(255) NOT NULL UNIQUE (UUID), `thumbnail_name` VARCHAR(255) (UUID), `file_size` BIGINT NOT NULL, `created_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, `updated_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
  * インデックス: `idx_mods_title` (`title`)、 `idx_mods_user` (`user_id`)、 `idx_mods_version_loader` (`version_id`, `loader_id`)
* **DeletionRequest (`deletion_requests`)**: `id` BIGINT AUTO_INCREMENT PRIMARY KEY, `mod_id` BIGINT NOT NULL (ManyToOne, FK → `mods.id` ON DELETE CASCADE), `user_id` BIGINT NOT NULL (ManyToOne, FK → `users.id`), `reason` TEXT, `status` VARCHAR(20) NOT NULL (`PENDING` / `APPROVED` / `REJECTED`), `requested_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, `decided_at` TIMESTAMP NULL
  * `status` の値: `PENDING`（申請中）、`APPROVED`（承認済み）、`REJECTED`（却下）。
  * `mods.withdrawn_at` と `withdrawn_reason` で非公開状態を管理。通常の削除申請ではDBレコード・申請履歴・実ファイルを保持する。旧DBに残るCASCADE制約は通常フローでは発動させない。

## 3. クラス設計（MVC + バッチ処理）

* **Controller層（ルーティング）**
  * `AuthController`: ログイン・新規登録
  * `ModController`: 一覧、詳細、新規投稿、編集（`@PreAuthorize` で所有権チェック）
  * `DownloadController`: ファイルストリーム配信
  * `AdminController`: 管理者機能（`@PreAuthorize("hasRole('ADMIN')")`）
  * `GlobalExceptionHandler`: 全体エラー・404欠損エラーのハンドリング
* **Service層（トランザクション境界）**
  * `ModService`
    * `create(...)`: DB保存（`@Transactional`）と、一時ディレクトリを用いたファイル移動ロジック。移動失敗時は補償処理としてModのDBレコードを削除し、ログに記録する。
    * `update(...)`: 自身のMODの編集（所有権チェック付き）。
    * `requestDeletion(...)`: 削除申請を作成する（`status = PENDING`）。
    * `findMods(...)`: 絞り込み検索と一覧取得（20件/ページのページネーション）。
  * `AdminService`
    * `approveDeletion(...)`: 削除申請の `status` を `APPROVED` に更新し、同一トランザクションでModを論理削除する。DB、申請履歴、実ファイルは保持する。
    * `rejectDeletion(...)`: 削除申請の `status` を `REJECTED` に更新する。Modは変更しない。
    * `addMaster(...)`: マイクラのバージョンやローダーの新規追加。
* **Batch層（新設）**
  * `FileCleanupScheduler`: `@Scheduled` を用い、毎日深夜に次のジョブを実行する。
    * `cleanupOrphanFiles()`: DBとファイルシステムを突き合わせて、DBに存在しない実ファイル（孤児ファイル）を削除する。
    * `cleanupOrphanModRecords()`: 実ファイル（`.jar`・サムネイル）のないModを検知し、ログ付きで非公開にする。本番の自動削除・整合処理は停止。
* **Repository層**
  * 各種 `JpaRepository` 継承インターフェース

## 4. 処理フロー補足

### 4.1 投稿フロー補足
* DB保存確定（コミット成功）後の本番ディレクトリへのファイル移動に失敗した場合は、補償処理としてModのDBレコードを削除し、ログに記録する。移動成功時のみ投稿完了とする。
* 移動失敗で生じる「実ファイルのないModレコード」は、夜間バッチの `cleanupOrphanModRecords()` でも検出・非公開にする。

### 4.2 削除申請フロー補足
* 承認時は、削除申請の `status` を `APPROVED` に更新し、Modの `withdrawn_at` を設定する。公開一覧・詳細・ダウンロード・画像配信・編集の対象外とする。
* 管理者が通報に対応して公開停止する場合も同じ論理削除を使用する。管理者は非公開管理画面から実ファイルの再検査後に復元可能。
* 却下時は、削除申請の `status` を `REJECTED` に更新する。Modは変更せず、ダッシュボードへ戻る。

### 4.3 フローチャートPNGについての注意
* リポジトリ直下の `画面遷移図.png` / `投稿フロー.png` / `削除申請フロー.png` は v2.1 時点のフロー表示のままであり、v2.2 の変更および一般公開前の改修（論理削除・通報・復元）は反映されていない。現行仕様は本文と [一般公開前の運用ガイド](public-deployment.md) を参照。
* テキストのみのプッシュではPNGを更新できないため、図の書き直しは後日行う。図と本文が食い違う場合は、本文（本設計書および要件定義書 v2.2）を正とする。
