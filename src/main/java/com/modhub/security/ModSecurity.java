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
 */
@Component("modSecurity")
public class ModSecurity {

    private final ModRepository modRepository;

    public ModSecurity(ModRepository modRepository) {
        this.modRepository = modRepository;
    }

    /** 指定されたMODの作成者本人の場合に true を返す。 */
    public boolean isOwner(Long modId, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return false;
        }
        Optional<Mod> mod = modRepository.findById(modId);
        return mod.isPresent()
                && mod.get().getUser() != null
                && mod.get().getUser().getUsername().equals(authentication.getName());
    }
}
