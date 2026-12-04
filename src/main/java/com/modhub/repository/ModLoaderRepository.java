package com.modhub.repository;

import com.modhub.model.ModLoader;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Mod ローダーのマスタ（{@link ModLoader}）を扱うリポジトリ。
 * 基本的な CRUD は {@link JpaRepository} が提供し、ここでは名前による取得・存在確認のみを追加する。
 */
public interface ModLoaderRepository extends JpaRepository<ModLoader, Long> {

    /** ローダー名が一致するマスタを取得する。 */
    Optional<ModLoader> findByName(String name);

    /** 同名のローダーが既に登録されているか（重複登録の防止用）。 */
    boolean existsByName(String name);
}
