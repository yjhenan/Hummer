package com.didi.hummer.component.text;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * 行高换算（T20 增补，ADR-0017）：Android 8 用 setLineSpacing 补差值，
 * 差值为“行高 − 字体高度”，与 setLineHeight 内部算法相同。
 * 组件没有现成的设备测试方式，这里只测纯换算；真实绘制由宿主页面在 API 34 / 26 上验收。
 */
public class TextLineHeightTest {

    @Test
    public void extraIsTheDifferenceBetweenLineHeightAndFontHeight() {
        // 行高比字体高：增加行距。
        assertEquals(60, Text.lineSpacingExtraPx(100, 40));
        // 行高正好等于字体高度：不增加行距。
        assertEquals(0, Text.lineSpacingExtraPx(40, 40));
        // 行高比字体矮：负的额外行距（基线距离变小），setLineSpacing 接受负值。
        assertEquals(-10, Text.lineSpacingExtraPx(30, 40));
    }

    @Test
    public void fontSizeChangesKeepTheSameDifference() {
        // 字体高度变了，按新字体高度重新算差值，基线的目标距离不变。
        assertEquals(60, Text.lineSpacingExtraPx(100, 40));
        assertEquals(30, Text.lineSpacingExtraPx(100, 70));
    }
}
