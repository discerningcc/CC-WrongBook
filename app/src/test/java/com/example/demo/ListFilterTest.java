package com.example.demo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ListFilterTest {

    /** 与列表页一致的顺序：0 全部、1 待复习、2 已斩、3 收藏 */
    private static int[] emptyStates() {
        return new int[4];
    }

    private static int[] noneLevel() {
        return new int[]{-1, 0};
    }

    @Test
    public void tapTogglesIncludeAndClearByAll() {
        int[] s = emptyStates();
        s = ListFilter.tapCategory(s, 2);
        assertEquals(ListFilter.INCLUDE, s[2]);
        assertTrue(ListFilter.anyCategoryActive(s));

        s = ListFilter.tapCategory(s, 2);
        assertEquals(ListFilter.NONE, s[2]);
        assertFalse(ListFilter.anyCategoryActive(s));

        s = ListFilter.tapCategory(s, 1);
        s = ListFilter.tapCategory(s, 3);
        s = ListFilter.tapCategory(s, 0);
        assertEquals(ListFilter.NONE, s[1]);
        assertEquals(ListFilter.NONE, s[3]);
    }

    @Test
    public void longPressTogglesExcludeAndBeatsInclude() {
        int[] s = emptyStates();
        s = ListFilter.longPressCategory(s, 2);
        assertEquals(ListFilter.EXCLUDE, s[2]);
        assertEquals("除已斩", ListFilter.label("已斩", s[2]));

        s = ListFilter.longPressCategory(s, 2);
        assertEquals(ListFilter.NONE, s[2]);

        s = ListFilter.tapCategory(s, 3);
        s = ListFilter.longPressCategory(s, 3);
        assertEquals(ListFilter.EXCLUDE, s[3]);
    }

    @Test
    public void allChipIgnoresLongPress() {
        int[] s = emptyStates();
        s = ListFilter.tapCategory(s, 1);
        int[] after = ListFilter.longPressCategory(s, 0);
        assertArrayEquals(s, after);
    }

    @Test
    public void categoryStatesSurviveIndependently() {
        int[] s = emptyStates();
        s = ListFilter.tapCategory(s, 1);
        s = ListFilter.longPressCategory(s, 2);
        assertEquals(ListFilter.INCLUDE, s[1]);
        assertEquals(ListFilter.EXCLUDE, s[2]);
        assertEquals(ListFilter.NONE, s[3]);
    }

    @Test
    public void levelTapCancelsIncludeAndExclude() {
        int[] st = noneLevel();
        st = ListFilter.tapLevel(st, 3);
        assertEquals(3, st[ListFilter.LEVEL_VALUE]);
        assertEquals(0, st[ListFilter.LEVEL_EXCLUDED]);

        st = ListFilter.tapLevel(st, 3);
        assertEquals(-1, st[ListFilter.LEVEL_VALUE]);

        // 排除态单击也走「取消」，与类别行同一出口
        st = ListFilter.longPressLevel(st, 3);
        assertEquals(3, st[ListFilter.LEVEL_VALUE]);
        assertEquals(1, st[ListFilter.LEVEL_EXCLUDED]);
        st = ListFilter.tapLevel(st, 3);
        assertEquals(-1, st[ListFilter.LEVEL_VALUE]);
        assertEquals(0, st[ListFilter.LEVEL_EXCLUDED]);
    }

    @Test
    public void categoryTapCancelsExcludeToo() {
        int[] s = emptyStates();
        s = ListFilter.longPressCategory(s, 2);
        assertEquals(ListFilter.EXCLUDE, s[2]);
        s = ListFilter.tapCategory(s, 2);
        assertEquals(ListFilter.NONE, s[2]);
    }

    @Test
    public void levelLongPressTwiceClearsAndAllChipStaysSafe() {
        int[] st = noneLevel();
        st = ListFilter.longPressLevel(st, 1);
        st = ListFilter.longPressLevel(st, 1);
        assertEquals(-1, st[ListFilter.LEVEL_VALUE]);

        int[] keep = ListFilter.longPressLevel(st, -1);
        assertArrayEquals(st, keep);
    }

    @Test
    public void levelMatchesHonoursBothDirections() {
        int[] include = {2, 0};
        assertTrue(ListFilter.levelMatches(include, 2));
        assertFalse(ListFilter.levelMatches(include, 4));

        int[] exclude = {2, 1};
        assertFalse(ListFilter.levelMatches(exclude, 2));
        assertTrue(ListFilter.levelMatches(exclude, 4));

        int[] all = noneLevel();
        assertTrue(ListFilter.levelMatches(all, 5));
    }

    @Test
    public void switchingLevelReplacesPreviousChoice() {
        int[] st = noneLevel();
        st = ListFilter.longPressLevel(st, 4);
        st = ListFilter.tapLevel(st, 0);
        assertEquals(0, st[ListFilter.LEVEL_VALUE]);
        assertEquals(0, st[ListFilter.LEVEL_EXCLUDED]);
    }

    @Test
    public void levelLabelUsesExcludePrefix() {
        assertEquals("S", ListFilter.levelLabel("S", ListFilter.NONE));
        assertEquals("S", ListFilter.levelLabel("S", ListFilter.INCLUDE));
        assertEquals("除 S", ListFilter.levelLabel("S", ListFilter.EXCLUDE));
    }
}
