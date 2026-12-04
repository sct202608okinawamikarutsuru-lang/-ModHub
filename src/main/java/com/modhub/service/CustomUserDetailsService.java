package com.modhub.service;

import com.modhub.model.User;
import com.modhub.repository.UserRepository;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Spring Security の認証に、ModHub の {@link User} を橋渡しするサービス。
 *
 * <p>Spring Security は認証時に {@link UserDetailsService} 経由で
 * ユーザー情報を取得する。本クラスはユーザー名で自前のユーザーテーブルを検索し、
 * パスワードハッシュとロールを Security が扱える {@link UserDetails} 形式へ
 * 変換して返す。実際のパスワード照合は Security 側 (PasswordEncoder) が行うため、
 * ここでは照合自体は行わない。</p>
 */
@Service
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * ユーザー名から認証用ユーザー情報を組み立てる。
     *
     * @param username ログイン画面等で入力されたユーザー名
     * @return ユーザー名・パスワードハッシュ・権限を持つ {@link UserDetails}
     * @throws UsernameNotFoundException 該当ユーザーが存在しない場合。
     *         Security はこの例外を受けて認証失敗として処理する
     */
    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("ユーザーが見つかりません: " + username));
        // ロールは文字列 (例: ROLE_ADMIN) をそのまま権限として渡す。
        // 現状は1ユーザー1ロールのため、権限リストは要素1件のみ。
        return new org.springframework.security.core.userdetails.User(
                user.getUsername(),
                user.getPassword(),
                List.of(new SimpleGrantedAuthority(user.getRole())));
    }
}
