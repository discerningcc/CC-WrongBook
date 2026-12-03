package com.example.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class QuestionActionsTest {

    private Question normal() {
        Question q = new Question("题干", "答案");
        q.excluded = false;
        return q;
    }

    private Question excluded() {
        Question q = new Question("题干", "答案");
        q.excluded = true;
        return q;
    }

    private Question favorited() {
        Question q = new Question("题干", "答案");
        q.favorite = true;
        return q;
    }

    @Test
    public void normalQuestionMenu() {
        assertArrayEquals(new String[]{"修改", "重学", "斩题", "多选", "删除"}, QuestionActions.menuLabels(normal()));
    }

    @Test
    public void excludedQuestionMenuHidesRestudy() {
        assertArrayEquals(new String[]{"修改", "恢复", "多选", "删除"}, QuestionActions.menuLabels(excluded()));
    }

    @Test
    public void deleteIsAlwaysDanger() {
        assertEquals(4, QuestionActions.dangerIndexOf(normal()));
        assertEquals(3, QuestionActions.dangerIndexOf(excluded()));
    }

    @Test
    public void kindMappingNormal() {
        Question q = normal();
        assertEquals(QuestionActions.EDIT, QuestionActions.kindAt(q, 0));
        assertEquals(QuestionActions.RESTUDY, QuestionActions.kindAt(q, 1));
        assertEquals(QuestionActions.EXCLUDE, QuestionActions.kindAt(q, 2));
        assertEquals(QuestionActions.MULTI, QuestionActions.kindAt(q, 3));
        assertEquals(QuestionActions.DELETE, QuestionActions.kindAt(q, 4));
    }

    @Test
    public void kindMappingExcluded() {
        Question q = excluded();
        assertEquals(QuestionActions.EDIT, QuestionActions.kindAt(q, 0));
        assertEquals(QuestionActions.RESTORE, QuestionActions.kindAt(q, 1));
        assertEquals(QuestionActions.MULTI, QuestionActions.kindAt(q, 2));
        assertEquals(QuestionActions.DELETE, QuestionActions.kindAt(q, 3));
    }

    @Test
    public void nullQuestionFallsBackToNormal() {
        assertArrayEquals(new String[]{"修改", "重学", "斩题", "多选", "删除"}, QuestionActions.menuLabels(null));
        assertEquals(QuestionActions.RESTUDY, QuestionActions.kindAt(null, 1));
        assertEquals(QuestionActions.MULTI, QuestionActions.kindAt(null, 3));
    }

    // ==================== 批量 ====================

    /** 斩题只作用于未斩题：混合选择时已斩题被跳过 */
    @Test
    public void batchExcludeSkipsAlreadyExcluded() {
        List<Question> selected = Arrays.asList(normal(), excluded(), normal());
        assertEquals(2, QuestionActions.batchTargets(selected, QuestionActions.BATCH_EXCLUDE).size());
    }

    /** 恢复只作用于已斩题：未斩题被跳过 */
    @Test
    public void batchRestoreSkipsNotExcluded() {
        List<Question> selected = Arrays.asList(normal(), excluded(), excluded());
        assertEquals(2, QuestionActions.batchTargets(selected, QuestionActions.BATCH_RESTORE).size());
    }

    @Test
    public void batchDeleteKeepsAll() {
        assertEquals(3, QuestionActions.batchTargets(
                Arrays.asList(normal(), excluded(), normal()), QuestionActions.BATCH_DELETE).size());
    }

    @Test
    public void batchTargetsToleratesNullAndEmpty() {
        assertTrue(QuestionActions.batchTargets(null, QuestionActions.BATCH_DELETE).isEmpty());
        List<Question> withNull = new ArrayList<>();
        withNull.add(null);
        assertTrue(QuestionActions.batchTargets(withNull, QuestionActions.BATCH_DELETE).isEmpty());
    }

    @Test
    public void batchTitlesCarryCount() {
        assertEquals("斩 3 题", QuestionActions.batchTitle(QuestionActions.BATCH_EXCLUDE, 3));
        assertEquals("恢复 2 题", QuestionActions.batchTitle(QuestionActions.BATCH_RESTORE, 2));
        assertEquals("删除 5 道题", QuestionActions.batchTitle(QuestionActions.BATCH_DELETE, 5));
    }

    @Test
    public void batchMessagesSayConsequence() {
        assertTrue(QuestionActions.batchMessage(QuestionActions.BATCH_EXCLUDE, 4).contains("退出复习队列"));
        assertTrue(QuestionActions.batchMessage(QuestionActions.BATCH_RESTORE, 4).contains("保留当前等级"));
        assertTrue(QuestionActions.batchMessage(QuestionActions.BATCH_DELETE, 4).contains("无法恢复"));
    }

    @Test
    public void batchButtonsMatchSingleQuestionStyle() {
        assertEquals("确认斩题", QuestionActions.batchButton(QuestionActions.BATCH_EXCLUDE, 3));
        assertEquals("确认恢复", QuestionActions.batchButton(QuestionActions.BATCH_RESTORE, 3));
        assertEquals("删除 3 道", QuestionActions.batchButton(QuestionActions.BATCH_DELETE, 3));
    }

    /** 批量动作编号与单题动作不重叠：页面同一套 kind 分支里不会互相误判 */
    @Test
    public void batchKindsDoNotCollideWithSingleKinds() {
        int[] single = {QuestionActions.EDIT, QuestionActions.RESTUDY, QuestionActions.EXCLUDE,
                QuestionActions.RESTORE, QuestionActions.DELETE, QuestionActions.MULTI};
        int[] batch = {QuestionActions.BATCH_EXCLUDE, QuestionActions.BATCH_RESTORE,
                QuestionActions.BATCH_DELETE, QuestionActions.BATCH_FAVORITE,
                QuestionActions.BATCH_UNFAVORITE};
        for (int b : batch) {
            for (int s : single) {
                assertNotEquals(s, b);
            }
        }
        for (int i = 0; i < batch.length; i++) {
            for (int j = i + 1; j < batch.length; j++) {
                assertNotEquals(batch[i], batch[j]);
            }
        }
    }

    // ==================== 批量收藏 ====================

    /** 收藏只作用于未收藏题：混合选择时已收藏的跳过 */
    @Test
    public void batchFavoriteSkipsAlreadyFavorited() {
        List<Question> selected = Arrays.asList(favorited(), normal(), normal());
        assertEquals(2, QuestionActions.batchTargets(selected, QuestionActions.BATCH_FAVORITE).size());
    }

    /** 取消收藏只作用于已收藏题：未收藏的跳过 */
    @Test
    public void batchUnfavoriteSkipsNotFavorited() {
        List<Question> selected = Arrays.asList(favorited(), normal(), favorited());
        assertEquals(2, QuestionActions.batchTargets(selected, QuestionActions.BATCH_UNFAVORITE).size());
    }

    /** 混合选择时按钮走「收藏」方向，已收藏的不重复处理 */
    @Test
    public void favoriteKindPrefersAddOnMixed() {
        List<Question> selected = Arrays.asList(favorited(), normal());
        assertEquals(QuestionActions.BATCH_FAVORITE, QuestionActions.favoriteKindFor(selected));
    }

    /** 全部已收藏时按钮翻成「取消收藏」 */
    @Test
    public void favoriteKindSwitchesToUndoWhenAllFavorited() {
        List<Question> selected = Arrays.asList(favorited(), favorited());
        assertEquals(QuestionActions.BATCH_UNFAVORITE, QuestionActions.favoriteKindFor(selected));
    }

    /** 没有选中时按「收藏 0」展示，不出现「取消收藏 0」 */
    @Test
    public void favoriteKindDefaultsToAddWhenEmptyOrNull() {
        assertEquals(QuestionActions.BATCH_FAVORITE, QuestionActions.favoriteKindFor(null));
        assertEquals(QuestionActions.BATCH_FAVORITE, QuestionActions.favoriteKindFor(new ArrayList<>()));
        List<Question> withNull = new ArrayList<>();
        withNull.add(null);
        assertEquals(QuestionActions.BATCH_FAVORITE, QuestionActions.favoriteKindFor(withNull));
    }

    @Test
    public void favoriteBarLabelAndToastCarryCount() {
        assertEquals("收藏 3", QuestionActions.favoriteBarLabel(QuestionActions.BATCH_FAVORITE, 3));
        assertEquals("取消收藏 2", QuestionActions.favoriteBarLabel(QuestionActions.BATCH_UNFAVORITE, 2));
        assertEquals("已收藏 3 道题", QuestionActions.favoriteToast(QuestionActions.BATCH_FAVORITE, 3));
        assertEquals("已取消收藏 2 道题", QuestionActions.favoriteToast(QuestionActions.BATCH_UNFAVORITE, 2));
    }

    @Test
    public void favoriteTargetsTolerateNullAndEmpty() {
        assertTrue(QuestionActions.batchTargets(null, QuestionActions.BATCH_FAVORITE).isEmpty());
        assertTrue(QuestionActions.batchTargets(null, QuestionActions.BATCH_UNFAVORITE).isEmpty());
        List<Question> withNull = new ArrayList<>();
        withNull.add(null);
        assertTrue(QuestionActions.batchTargets(withNull, QuestionActions.BATCH_FAVORITE).isEmpty());
    }
}
