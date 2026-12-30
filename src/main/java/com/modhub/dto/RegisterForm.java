package com.modhub.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;

/**
 * 新規ユーザー登録フォームの入力値を受ける DTO。
 *
 * <p>ここではフィールド単体で判定できる制約（必須・文字数）のみを
 * Bean Validation の注釈で宣言する。「パスワードと確認用パスワードの一致」や
 * 「ユーザー名の重複」といった、他の値や DB の状態に依存する検証は注釈では
 * 表現できないため、AuthController 側で BindingResult に追加する形で実装している。</p>
 */
public class RegisterForm {

    /** ユーザー名。必須で、3〜50 文字。重複可否はコントローラで別途確認する。 */
    @NotBlank(message = "ユーザー名は必須です")
    @Size(min = 3, max = 50, message = "ユーザー名は3〜50文字で入力してください")
    @Pattern(regexp = "[a-zA-Z0-9_-]+", message = "ユーザー名は英数字、ハイフン、アンダースコアのみ使用できます")
    private String username;

    /** パスワード。必須で、最低 12 文字（UTF-8 で72バイト以下）。保存時はハッシュ化される。 */
    @NotBlank(message = "パスワードは必須です")
    @Size(min = 12, max = 72, message = "パスワードは12〜72文字で入力してください")
    private String password;

    /**
     * 確認用パスワード。必須チェックのみをここで行い、
     * password 本体との一致確認はコントローラ側で行う。
     */
    @NotBlank(message = "パスワード（確認）は必須です")
    @Size(max = 72)
    private String passwordConfirm;

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getPasswordConfirm() {
        return passwordConfirm;
    }

    public void setPasswordConfirm(String passwordConfirm) {
        this.passwordConfirm = passwordConfirm;
    }
}
