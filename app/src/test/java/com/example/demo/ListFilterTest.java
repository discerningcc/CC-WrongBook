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

    private static int[] emptyLevel() {
        return ListFilter.emptyLevelState();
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
    public void levelTapKeepsSingleIncludeAndCancels() {
        int[] st = emptyLevel();
        st = ListFilter.tapLevel(st, 3);
        assertEquals(3, st[ListFilter.LEVEL_INCLUDE]);

        // 点另一个等级 = 替换包含项，仍然只有一枚
        st = ListFilter.tapLevel(st, 2);
        assertEquals(2, st[ListFilter.LEVEL_INCLUDE]);

        st = ListFilter.tapLevel(st, 2);
        assertEquals(-1, st[ListFilter.LEVEL_INCLUDE]);
        assertFalse(ListFilter.anyLevelActive(st));

        // 从排除态单击 → 直接进入选中态
        st = ListFilter.longPressLevel(st, 1);
        assertTrue(ListFilter.isLevelExcluded(st, 1));
        st = ListFilter.tapLevel(st, 1);
        assertEquals(1, st[ListFilter.LEVEL_INCLUDE]);
        assertFalse(ListFilter.isLevelExcluded(st, 1));
    }

    @Test
    public void categoryTapFromExcludeEntersInclude() {
        int[] s = emptyStates();
        s = ListFilter.longPressCategory(s, 2);
        assertEquals(ListFilter.EXCLUDE, s[2]);
        s = ListFilter.tapCategory(s, 2);
        assertEquals(ListFilter.INCLUDE, s[2]);
        s = ListFilter.tapCategory(s, 2);
        assertEquals(ListFilter.NONE, s[2]);
    }

    @Test
    public void levelLongPressAccumulatesExcludes() {
        int[] st = emptyLevel();
        st = ListFilter.longPressLevel(st, 0);
        st = ListFilter.longPressLevel(st, 2);
        st = ListFilter.longPressLevel(st, 4);
        assertTrue(ListFilter.isLevelExcluded(st, 0));
        assertTrue(ListFilter.isLevelExcluded(st, 2));
        assertTrue(ListFilter.isLevelExcluded(st, 4));
        assertFalse(ListFilter.isLevelExcluded(st, 1));
        assertTrue(ListFilter.anyLevelActive(st));

        // 再长按一次只移除这一枚，其余排除保留
        st = ListFilter.longPressLevel(st, 2);
        assertFalse(ListFilter.isLevelExcluded(st, 2));
        assertTrue(ListFilter.isLevelExcluded(st, 0));
        assertTrue(ListFilter.isLevelExcluded(st, 4));

        // 单击已排除项 → 进入选中态，其余排除一并清空
        st = ListFilter.tapLevel(st, 4);
        assertEquals(4, st[ListFilter.LEVEL_INCLUDE]);
        for (int i = 0; i < ListFilter.LEVEL_COUNT; i++) {
            assertFalse(ListFilter.isLevelExcluded(st, i));
        }

        // 长按「全部」不参与反选
        int[] keep = ListFilter.longPressLevel(st, -1);
        assertArrayEquals(st, keep);

        // 点「全部」清空两侧
        st = ListFilter.tapLevel(st, -1);
        assertFalse(ListFilter.anyLevelActive(st));
        assertEquals(-1, st[ListFilter.LEVEL_INCLUDE]);
    }

    @Test
    public void levelMatchesHonoursBothDirections() {
        int[] include = ListFilter.tapLevel(emptyLevel(), 2);
        assertTrue(ListFilter.levelMatches(include, 2));
        assertFalse(ListFilter.levelMatches(include, 4));

        int[] exclude = emptyLevel();
        exclude = ListFilter.longPressLevel(exclude, 2);
        exclude = ListFilter.longPressLevel(exclude, 5);
        assertFalse(ListFilter.levelMatches(exclude, 2));
        assertFalse(ListFilter.levelMatches(exclude, 5));
        assertTrue(ListFilter.levelMatches(exclude, 4));

        int[] all = emptyLevel();
        assertTrue(ListFilter.levelMatches(all, 5));
    }

    @Test
    public void excludeClearsIncludeAndIncludeClearsExcludes() {
        int[] st = ListFilter.tapLevel(emptyLevel(), 3);
        st = ListFilter.longPressLevel(st, 1);   // 加排除 → 清掉包含项
        assertEquals(-1, st[ListFilter.LEVEL_INCLUDE]);
        assertTrue(ListFilter.isLevelExcluded(st, 1));

        st = ListFilter.longPressLevel(st, 0);   // 再加一枚，两枚并存
        assertTrue(ListFilter.isLevelExcluded(st, 0));
        assertTrue(ListFilter.isLevelExcluded(st, 1));

        st = ListFilter.tapLevel(st, 4);         // 设包含 → 清空全部排除
        assertEquals(4, st[ListFilter.LEVEL_INCLUDE]);
        for (int i = 0; i < ListFilter.LEVEL_COUNT; i++) {
            assertFalse(ListFilter.isLevelExcluded(st, i));
        }
    }

    @Test
    public void levelLabelUsesExcludePrefix() {
        assertEquals("S", ListFilter.levelLabel("S", ListFilter.NONE));
        assertEquals("S", ListFilter.levelLabel("S", ListFilter.INCLUDE));
        assertEquals("除 S", ListFilter.levelLabel("S", ListFilter.EXCLUDE));
    }
}
