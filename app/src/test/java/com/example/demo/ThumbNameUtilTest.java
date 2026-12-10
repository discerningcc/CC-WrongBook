package com.example.demo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 缩略图缓存文件名规则单测：生成、反解、老 md5 名识别不出。
 */
public class ThumbNameUtilTest {

    @Test
    public void nameOf_containsStemTimeWidthAndMargin() {
        assertEquals("209eba8c-uuid_1764000000123_w200_m4.jpg",
                ThumbNameUtil.nameOf("209eba8c-uuid.jpg", 1764000000123L, 200, 4));
    }

    @Test
    public void nameOf_marginPercentChangesName() {
        // 比例进名字：改设置就换一份缓存，不会命中旧图
        String a = ThumbNameUtil.nameOf("q.jpg", 1764000000123L, 200, 4);
        String b = ThumbNameUtil.nameOf("q.jpg", 1764000000123L, 200, 10);
        assertNotEquals(a, b);
        assertTrue(a.contains("_m4."));
        assertTrue(b.contains("_m10."));
    }

    @Test
    public void parse_roundTripsNameOf() {
        String[] p = ThumbNameUtil.parse(
                ThumbNameUtil.nameOf("3573232d-1791-473e-bbe1-7281ae62f203_ab12.jpg", 1764000000123L, 320, 6));
        assertEquals("3573232d-1791-473e-bbe1-7281ae62f203_ab12", p[0]);
        assertEquals("1764000000123", p[1]);
        assertEquals("320", p[2]);
        assertEquals("6", p[3]);
    }

    @Test
    public void parse_oldNameWithoutMarginKeepsEmptyFourthSegment() {
        // 老缓存（没有 _m 段）仍能认出原图和列宽，第四段为空，扫缓存时按比例 0 对待
        String[] p = ThumbNameUtil.parse("x_1764000000123_w200.jpg");
        assertEquals("x", p[0]);
        assertEquals("200", p[2]);
        assertEquals("", p[3]);
    }

    @Test
    public void stemOf_stripsDirectoryAndLastExtension() {
        assertEquals("a_b", ThumbNameUtil.stemOf("/data/user/0/x/app_images/a_b.jpg"));
        assertEquals("a_b", ThumbNameUtil.stemOf("a_b.png"));
        assertEquals("noext", ThumbNameUtil.stemOf("noext"));
        assertEquals("", ThumbNameUtil.stemOf(null));
    }

    @Test
    public void parse_rejectsOldMd5NamesAndMalformed() {
        assertNull(ThumbNameUtil.parse("5d41402abc4b2a76b9719d911017c592.jpg"));   // 老 md5 缓存
        assertNull(ThumbNameUtil.parse("x_123_w200.png"));                        // 后缀不对
        assertNull(ThumbNameUtil.parse("x_123_wabc.jpg"));                        // 宽度不是数字
        assertNull(ThumbNameUtil.parse("x_w200.jpg"));                            // 缺修改时间
    }
}
