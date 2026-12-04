package com.modhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * アプリケーション全体の起動確認テスト (スモークテスト)。
 *
 * <p>個別機能の検証は各機能のテストクラスが担い、ここでは
 * 「Spring の ApplicationContext がエラーなく組み上がるか」だけを確認する。
 * Bean定義の不足・循環参照・設定値の不整合などがあると、このテストが落ちて
 * 早期に気付ける。</p>
 */
@SpringBootTest
class ModHubApplicationTests {

    /**
     * コンテキストが正常にロードされること。
     * メソッド本体が空なのは仕様で、{@code @SpringBootTest} による
     * コンテキスト構築自体が成功すればテスト合格となる。
     */
    @Test
    void contextLoads() {
    }
}
