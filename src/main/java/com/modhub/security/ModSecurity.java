package com.modhub.security;

import com.modhub.model.Mod;
import com.modhub.repository.ModRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * メソッドレベルの所有権チェック用 Bean。
 * コントローラの @PreAuthorize から参照する。
 * 例: @PreAuthorize("@modSecurity.isOwner(#id, authentication)")
 *
 * <p>URL ベースの制御 (SecurityConfig) では「ログインしているか」「管理者か」までしか
 * 判定できない。編集・削除のように「対象リソースの作成者本人だけ許可したい」操作は、
 * DB を引いて所有者を確かめる必要があるため、この Bean に切り出している。
 * Bean 名を "modSecurity" と明示しているのは、SpEL 式から {@code @modSecurity} で
 * 参照できるようにするため。</p>
 */
@Component("modSecurity")
public class ModSecurity {

    private final ModRepository modRepository;

    public ModSecurity(ModRepository modRepository) {
        this.modRepository = modRepository;
    }

    /**
     * 指定された Mod の作成者本人の場合に true を返す。
     *
     * @param modId          判定対象の Mod の ID
     * @param authentication 現在の認証情報 (SpEL の authentication から渡される)
     * @return 本人であれば true。それ以外 (未ログイン、匿名、Mod が存在しない、
     *         作成者が設定されていない、別ユーザー) はすべて false
     *
     * <p>認可チェックは「迷ったら拒否する」が原則のため、例外を投げずに
     * あらゆる異常系を false に寄せている。特に匿名ユーザーは Spring Security 上
     * isAuthenticated() が true になる場合があるため、principal の値でも明示的に弾く。</p>
     */
    public boolean isOwner(Long modId, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return false;
        }
        Optional<Mod> mod = modRepository.findByIdAndWithdrawnAtIsNull(modId);
        // 存在しない Mod や、作成者が紐付いていない Mod は所有者なしとして扱い false を返す
        return mod.isPresent()
                && mod.get().getUser() != null
                && mod.get().getUser().getUsername().equals(authentication.getName());
    }
}
