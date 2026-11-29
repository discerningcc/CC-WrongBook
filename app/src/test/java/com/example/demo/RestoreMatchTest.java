package com.example.demo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 覆盖还原的匹配与恢复点口径：不改文件、不碰 Context，宿主机直接跑。
 */
public class RestoreMatchTest {

    private static QuestionStorage.BankInfo bank(String id, String name, long updatedAt, int count) {
        QuestionStorage.BankInfo b = new QuestionStorage.BankInfo();
        b.id = id;
        b.name = name;
        b.updatedAt = updatedAt;
        b.count = count;
        return b;
    }

    @Test
    public void pickCandidates_idMatchWinsOverName() {
        List<QuestionStorage.BankInfo> banks = Arrays.asList(
                bank("a", "数学", 1000, 5),
                bank("b", "数学", 900, 7),
                bank("c", "数学（2）", 800, 3));
        List<QuestionStorage.BankInfo> picked = RestoreMatch.pickCandidates(banks, "b", "数学");
        assertEquals(1, picked.size());
        assertEquals("b", picked.get(0).id);
    }

    @Test
    public void pickCandidates_sameNameListsAllNewestFirst() {
        List<QuestionStorage.BankInfo> banks = new ArrayList<>(Arrays.asList(
                bank("a", "数学", 1000, 5),
                bank("b", "数学", 900, 7),
                bank("c", "数学（2）", 800, 3)));
        List<QuestionStorage.BankInfo> picked = RestoreMatch.pickCandidates(banks, "missing", "数学");
        assertEquals(2, picked.size());
        assertEquals("a", picked.get(0).id);
        assertEquals("b", picked.get(1).id);
    }

    @Test
    public void pickCandidates_unknownNameAndIdReturnsEmpty() {
        List<QuestionStorage.BankInfo> banks = Collections.singletonList(bank("x", "英语", 1, 2));
        assertTrue(RestoreMatch.pickCandidates(banks, "nope", "数学").isEmpty());
        assertTrue(RestoreMatch.pickCandidates(null, "nope", "数学").isEmpty());
    }

    @Test
    public void pickCandidates_capsAtFour() {
        List<QuestionStorage.BankInfo> banks = new ArrayList<>();
        for (int i = 0; i < 6; i++) banks.add(bank("id" + i, "数学", 100 + i, 1));
        List<QuestionStorage.BankInfo> picked = RestoreMatch.pickCandidates(banks, null, "数学");
        assertEquals(4, picked.size());
        assertEquals("id5", picked.get(0).id);
    }

    @Test
    public void isRestoreAlive_onlyFutureExpiry() {
        long now = 1_000_000L;
        assertTrue(RestoreMatch.isRestoreAlive(now + 1, now));
        assertFalse(RestoreMatch.isRestoreAlive(now, now));
        assertFalse(RestoreMatch.isRestoreAlive(0, now));
    }

    @Test
    public void remainingDays_roundsUpAndFloorsAtZero() {
        long day = 24L * 3600 * 1000;
        long now = 1_000_000L;
        assertEquals(0, RestoreMatch.remainingDays(now - 1, now));
        assertEquals(7, RestoreMatch.remainingDays(now + 7 * day, now));
        assertEquals(1, RestoreMatch.remainingDays(now + 1000, now));
    }

    @Test
    public void difference_returnsOnlyLeftSideExtras() {
        List<String> oldPaths = Arrays.asList("a", "b", "c", "b");
        List<String> keep = Arrays.asList("b", "c", "d");
        List<String> extra = RestoreMatch.difference(oldPaths, keep);
        assertEquals(Collections.singletonList("a"), extra);
        assertTrue(RestoreMatch.difference(null, keep).isEmpty());
        assertTrue(RestoreMatch.difference(Collections.singletonList("a"),
                Collections.singletonList("a")).isEmpty());
    }
}
