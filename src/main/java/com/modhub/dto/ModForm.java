package com.modhub.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * MOD の新規投稿・編集フォームの入力値を受ける DTO。
 *
 * <p>新規投稿と編集で共通利用する。アップロードされる jar／サムネイルの
 * ファイル自体はこの DTO には含めず、コントローラが別パラメータとして受け取る
 * （ファイルの必須チェックもコントローラ側で行う）。</p>
 *
 * <p>ここでの制約注釈は Bean Validation によるもので、コントローラの
 * {@code @Valid} と組み合わせて検証され、違反時は BindingResult 経由で
 * フォームにメッセージが表示される。</p>
 */
public class ModForm {

    /** タイトル。空白のみの入力も不可（NotBlank）とし、上限は 200 文字。 */
    @NotBlank(message = "タイトルは必須です")
    @Size(max = 200, message = "タイトルは200文字以内で入力してください")
    private String title;

    /** 説明文。任意入力のため必須制約は付けず、上限 5000 文字のみを制限する。 */
    @Size(max = 5000, message = "説明は5000文字以内で入力してください")
    private String description;

    /** 対応 Minecraft バージョン（マスタ）の ID。セレクトボックスの選択値が入る。 */
    private Long versionId;

    /** 対応ローダー（マスタ）の ID。セレクトボックスの選択値が入る。 */
    private Long loaderId;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Long getVersionId() {
        return versionId;
    }

    public void setVersionId(Long versionId) {
        this.versionId = versionId;
    }

    public Long getLoaderId() {
        return loaderId;
    }

    public void setLoaderId(Long loaderId) {
        this.loaderId = loaderId;
    }
}
