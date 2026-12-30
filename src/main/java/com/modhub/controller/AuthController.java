package com.modhub.controller;

import com.modhub.dto.RegisterForm;
import com.modhub.model.User;
import com.modhub.repository.UserRepository;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;

/**
 * 認証まわりの画面遷移を担うコントローラ。
 *
 * <p>ログイン画面の表示と、新規ユーザー登録（フォーム表示・登録処理）を扱う。
 * ログイン処理そのもの（認証の実行）は Spring Security のフィルタに任せるため、
 * ここではログイン画面を返すだけに留める。一方、登録は本アプリ固有の処理なので、
 * 重複チェックやパスワードのハッシュ化を含めてこのクラスで完結させる。</p>
 */
@Controller
public class AuthController {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthController(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * ログイン画面を表示する。
     * 認証失敗時などのパラメータ解釈はテンプレート側で行う。
     *
     * @return テンプレート名 "login"
     */
    @GetMapping("/login")
    public String login() {
        return "login";
    }

    /**
     * 新規登録フォームを表示する。
     * フォームのバインド・エラー表示のために空の {@link RegisterForm} をモデルに入れる。
     *
     * @param model ビューへ渡す属性
     * @return テンプレート名 "register"
     */
    @GetMapping("/register")
    public String registerForm(Model model) {
        model.addAttribute("registerForm", new RegisterForm());
        return "register";
    }

    /**
     * 新規ユーザー登録を行う。
     *
     * <p>流れ：まず {@code @Valid} による DTO の制約チェック（必須・文字数）が
     * {@code bindingResult} に集まる。加えて、DTO 単体では表現できない
     * 「パスワードと確認用パスワードの一致」と「ユーザー名の重複」をここで検証し、
     * 問題があれば対象フィールドのエラーとして同じ {@code bindingResult} に追加する。
     * こうすることで、アノテーション由来のエラーと業務チェック由来のエラーを
     * フォーム画面で一括表示できる。</p>
     *
     * <p>エラーが一つでもあれば登録フォームを再表示し（入力値は保持される）、
     * 問題がなければパスワードを平文のまま保存せず {@link PasswordEncoder} で
     * ハッシュ化してから保存する。権限は一般ユーザー固定（ROLE_USER）とし、
     * 登録後はログイン画面へリダイレクトする（{@code ?registered} は
     * 登録完了メッセージ表示用の目印）。</p>
     *
     * @param form 登録フォームの入力値
     * @param bindingResult バリデーション結果（エラー時はフォームを再表示する）
     * @param model ビューへ渡す属性（再表示時に Spring がフォーム等を補う）
     * @return エラー時は "register"、成功時はログイン画面へのリダイレクト
     */
    @PostMapping("/register")
    public synchronized String register(@Valid @ModelAttribute("registerForm") RegisterForm form,
                           BindingResult bindingResult, Model model) {
        // 確認用パスワードとの一致はフィールド単体の制約では表せないため、ここで照合する
        if (!Objects.equals(form.getPassword(), form.getPasswordConfirm())) {
            bindingResult.rejectValue("passwordConfirm", "mismatch", "パスワードが一致しません。");
        }
        // ユーザー名の重複は DB の状態に依存するため、リポジトリで存在確認する
        if (form.getUsername() != null && ("admin".equalsIgnoreCase(form.getUsername())
                || userRepository.existsByUsername(form.getUsername()))) {
            bindingResult.rejectValue("username", "duplicate", "そのユーザー名は既に使われています。");
        }
        if (form.getPassword() != null && form.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            bindingResult.rejectValue("password", "tooLong", "パスワードはUTF-8で72バイト以下にしてください。");
        }
        if (bindingResult.hasErrors()) {
            return "register";
        }
        if (userRepository.count() >= 10_000) {
            bindingResult.rejectValue("username", "capacity", "現在新規登録の受付上限に達しています。");
            return "register";
        }
        User user = new User(form.getUsername(),
                passwordEncoder.encode(form.getPassword()), "ROLE_USER");
        try {
            userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            bindingResult.rejectValue("username", "duplicate", "そのユーザー名は使用できません。");
            return "register";
        }
        return "redirect:/login?registered";
    }
}
