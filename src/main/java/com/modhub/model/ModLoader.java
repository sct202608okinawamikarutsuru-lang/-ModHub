package com.modhub.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Mod ローダー（Forge / Fabric など）を表すマスタエンティティ。
 *
 * <p>Mod が動作前提とするローダーとして {@link Mod} から参照される。
 * ローダー名（{@code name}）は一意であり、検索・絞り込みの軸になる。</p>
 */
@Entity
@Table(name = "mod_loaders")
public class ModLoader {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** ローダー名（例: Forge、Fabric）。重複登録を防ぐため一意。 */
    @Column(nullable = false, unique = true, length = 50)
    private String name;

    protected ModLoader() {
    }

    public ModLoader(String name) {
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
