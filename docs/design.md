# Minecraft MOD Hub 詳細設計書 (v2.1 - Spring Boot 堅牢化版)

## 1. 技術スタックとアーキテクチャ

* **バックエンド**: Java, Spring Boot, Spring Web MVC
* **データアクセス**: Spring Data JPA (Hibernate)
* **セキュリティ**: Spring Security
* **バッチ処理**: Spring Task (`@EnableScheduling`, `@Scheduled`)
* **テンプレートエンジン**: Thymeleaf

## 2. データベース設計 (JPA Entity / テーブル構造)

* **User (`users`)**: `id`, `username`, `password`(BCrypt), `role`(ROLE_USER/ROLE_ADMIN)
* **McVersion (`mc_versions`)**: `id`, `name`
* **ModLoader (`mod_loaders`)**: `id`, `name`
* **Mod (`mods`)**: `id`, `user_id`(ManyToOne), `title`, `description`, `version_id`(ManyToOne), `loader_id`(ManyToOne), `file_name`, `stored_file_name`(UUID), `thumbnail_name`(UUID), `file_size`
* **DeletionRequest (`deletion_requests`)**: `id`, `mod_id`(OneToOne/ManyToOne), `user_id`(ManyToOne), `reason`, `status`

## 3. クラス設計（MVC + バッチ処理）

* **Controller層（ルーティング）**
  * `AuthController`: ログイン・新規登録
  * `ModController`: 一覧、詳細、新規投稿、編集（`@PreAuthorize` で所有権チェック）
  * `DownloadController`: ファイルストリーム配信
  * `AdminController`: 管理者機能（`@PreAuthorize("hasRole('ADMIN')")`）
  * `GlobalExceptionHandler`: 全体エラー・404欠損エラーのハンドリング
* **Service層（トランザクション境界）**
  * `ModService`: DB保存（`@Transactional`）と、一時ディレクトリを用いたファイル移動ロジック
  * `AdminService`: 削除承認とDBレコード削除
* **Batch層（新設）**
  * `FileCleanupScheduler`: `@Scheduled` を用い、DBとファイルシステムを突き合わせて孤児ファイルを削除するジョブ
* **Repository層**
  * 各種 `JpaRepository` 継承インターフェース

