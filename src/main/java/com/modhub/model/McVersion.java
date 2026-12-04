package com.modhub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Minecraft のバージョンを表すマスタエンティティ。
 *
 * <p>Mod が対応するゲームバージョンとして {@link Mod} から参照される。
 * バージョン表記（{@code name}）は一意であり、検索・絞り込みの軸になる。</p>
 */
@Entity
@Table(name = "mc_versions")
public class McVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** バージョン表記（例: 1.20.1）。重複登録を防ぐため一意。 */
    @Column(nullable = false, unique = true, length = 50)
    private String name;

    protected McVersion() {
    }

    public McVersion(String name) {
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }
}
