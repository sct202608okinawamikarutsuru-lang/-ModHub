package com.modhub.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import com.modhub.security.PublicRateLimitFilter;

/**
 * Spring Security 設定。
 * - URLベースのアクセス制御: 未ログイン時は保護リソースからログインページへリダイレクト
 * - 管理者画面は ROLE_ADMIN のみ
 * - メソッドレベルの所有権チェックは @PreAuthorize + ModSecurity Bean で行う
 * - CSRF 対策は標準機能 (有効のまま)
 *
 * <p>認可は大きく2層に分かれる。第1層がこのクラスの URL ベースの制御
 * (誰でも閲覧可能か、ログイン必須か、管理者のみか) で、第2層が
 * 「その Mod の作成者本人かどうか」のようなリソース単位の制御であり、
 * 後者は URL だけでは表現できないためメソッドセキュリティ側に寄せている。</p>
 */
@Configuration
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    /**
     * パスワードのハッシュ化方式として BCrypt を提供する Bean。
     *
     * <p>登録時の保存とログイン時の照合の両方で使われる。BCrypt はソルト付きで
     * 計算コストも調整できるため、平文保存や高速なハッシュ (MD5 等) より安全。</p>
     *
     * @return BCrypt による PasswordEncoder
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * HTTP セキュリティ全体 (認可・フォームログイン・ログアウト・例外ハンドリング) を組み立てる。
     *
     * @param http Spring Security の設定用ビルダー
     * @return 構築済みのフィルタチェーン
     * @throws Exception 設定の組み立てに失敗した場合
     */
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .addFilterBefore(new PublicRateLimitFilter(), UsernamePasswordAuthenticationFilter.class)
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'none'; form-action 'self'"))
                        .referrerPolicy(referrer -> referrer.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .authorizeHttpRequests(auth -> auth
                        // 一覧・詳細・ダウンロードなど、未ログインでも使える公開ページと静的リソース。
                        // ログイン/登録ページとエラーページもここに含めないと、未ログイン時に到達できない。
                        .requestMatchers("/mods/new").authenticated()
                        .requestMatchers("/", "/mods", "/mods/{id}", "/mods/{id}/download",
                                "/thumbnails/{filename}", "/login", "/register",
                                "/css/**", "/js/**", "/images/**", "/error", "/403", "/mods/{id}/report", "/guidelines").permitAll()
                        // 管理者画面は ROLE_ADMIN を持つユーザーのみ (hasRole は接頭辞 ROLE_ を補う)
                        .requestMatchers("/admin/**").hasRole("ADMIN")
                        // 上記に列挙されなかった URL はすべてログイン必須にする (デフォルト拒否寄りの方針)
                        .anyRequest().authenticated()
                )
                // フォームログイン。自前のログインページを使い、認証処理も同じ URL で受け付ける。
                .formLogin(form -> form
                        .loginPage("/login")
                        .loginProcessingUrl("/login")
                        // 第2引数 true は「常にこの URL へ遷移する」指定。ログイン前に見ていたページへは戻らない。
                        .defaultSuccessUrl("/", true)
                        .failureUrl("/login?error")
                        .permitAll()
                )
                // ログアウト。成功後はトップページへ戻し、クエリパラメータでログアウト完了を表示できるようにする。
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/?logout")
                        .permitAll()
                )
                // 権限不足 (403) の場合はデフォルトのエラー画面ではなく専用ページを表示する。
                // なお未ログインで保護リソースへアクセスした場合は、403 ではなくログインページへリダイレクトされる。
                .exceptionHandling(ex -> ex
                        .accessDeniedPage("/403")
                );
        return http.build();
    }
}
