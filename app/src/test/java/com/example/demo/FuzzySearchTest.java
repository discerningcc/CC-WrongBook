package com.example.demo;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 模糊搜索打分单测：精确 0 分、相近按代价递增、纯数字不容错、多关键词取交集。
 * 拼音用假转换器，避免依赖 Android 的 ICU（本地单测跑不到）。
 */
public class FuzzySearchTest {

    /** 假拼音：把「三角」当 sjx、「面积」当 mj，其余给空串 */
    private static final FuzzySearch.Pinyin FAKE = text -> {
        StringBuilder sb = new StringBuilder();
        if (text.contains("三")) sb.append('s');
        if (text.contains("角")) sb.append('j');
        if (text.contains("形")) sb.append('x');
        if (text.contains("面")) sb.append('m');
        if (text.contains("积")) sb.append('j');
        return sb.toString();
    };

    private static List<String> tokens(String... ts) {
        return Arrays.asList(ts);
    }

    @Test
    public void exactSubstringIsZero() {
        assertEquals(0, FuzzySearch.score("三角形的面积", tokens("面积"), FAKE));
    }

    @Test
    public void emptyTokensAlwaysMatch() {
        assertEquals(0, FuzzySearch.score("任意文本", Collections.emptyList(), FAKE));
    }

    @Test
    public void subsequenceMatchesWithGaps() {
        // 字按顺序出现、中间隔着别的字：仍是命中，只是代价 > 0
        int cost = FuzzySearch.score("三角形 ABC 的面积", tokens("三角面积"), FAKE);
        assertTrue(cost > 0);
    }

    @Test
    public void subsequenceRequiresOrder() {
        // 顺序反过来不该命中（积、面在三、角之前不存在）
        assertEquals(FuzzySearch.NO_MATCH,
                FuzzySearch.score("三角形的面积", tokens("积面三角"), FAKE));
    }

    @Test
    public void oneTypoIsTolerated() {
        int cost = FuzzySearch.score("三角形内角和", tokens("三角型"), FAKE);
        assertEquals(60, cost);
    }

    @Test
    public void digitsNeverFuzzy() {
        // 题号只认精确：1345 不能因为差一位就命中 123
        assertEquals(FuzzySearch.NO_MATCH, FuzzySearch.score("1345", tokens("123"), FAKE));
        // 而真正包含的数字串仍是精确命中
        assertEquals(0, FuzzySearch.score("1234", tokens("123"), FAKE));
    }

    @Test
    public void pinyinInitialsMatch() {
        assertEquals(100, FuzzySearch.score("三角形内角和", tokens("sjx"), FAKE));
    }

    @Test
    public void everyTokenMustHit() {
        assertEquals(0, FuzzySearch.score("三角形的面积", tokens("三角", "面积"), FAKE));
        assertEquals(FuzzySearch.NO_MATCH,
                FuzzySearch.score("三角形的面积", tokens("三角", "周长"), FAKE));
    }

    @Test
    public void fuzzyCostsAddUp() {
        // 两个相近词各 60，合计 120：用于把「两处都错」的排到后面
        int cost = FuzzySearch.score("三角形内角和", tokens("三角型", "内角河"), FAKE);
        assertEquals(120, cost);
    }

    @Test
    public void exactIsCheaperThanFuzzy() {
        int exact = FuzzySearch.score("三角形的面积", tokens("三角"), FAKE);
        int fuzzy = FuzzySearch.score("三角形 ABC 的面积", tokens("三角面积"), FAKE);
        assertTrue(exact < fuzzy);
    }
}
