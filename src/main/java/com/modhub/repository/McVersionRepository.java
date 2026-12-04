package com.modhub.repository;

import com.modhub.model.McVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Minecraft バージョンのマスタ（{@link McVersion}）を扱うリポジトリ。
 * 基本的な CRUD は {@link JpaRepository} が提供し、ここでは名前による取得・存在確認のみを追加する。
 */
public interface McVersionRepository extends JpaRepository<McVersion, Long> {

    /** バージョン表記（名前）が一致するマスタを取得する。 */
    Optional<McVersion> findByName(String name);

    /** 同名のバージョンが既に登録されているか（重複登録の防止用）。 */
    boolean existsByName(String name);
}
