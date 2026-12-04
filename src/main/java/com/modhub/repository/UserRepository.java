package com.modhub.repository;

import com.modhub.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * ユーザー（{@link User}）の永続化を担うリポジトリ。
 * 基本的な CRUD は {@link JpaRepository} が提供し、ここではユーザー名による取得・存在確認のみを追加する。
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /** ユーザー名が一致するアカウントを取得する（ログイン認証用）。 */
    Optional<User> findByUsername(String username);

    /** 同じユーザー名が既に使われているか（登録時の重複チェック用）。 */
    boolean existsByUsername(String username);
}
