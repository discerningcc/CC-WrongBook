package com.example.demo;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 会话状态守卫与去重单测：
 * 归档单向（终态不能被旧副本写回进行中），同 id 只渲染状态最靠后的那一条。
 */
public class SessionDedupeTest {

    private static ReviewSession session(String id, String status, long start) {
        ReviewSession s = new ReviewSession();
        s.id = id;
        s.status = status;
        s.startTime = start;
        return s;
    }

    @Test
    public void allowsWrite_FINISHEDIsOneWay() {
        // 已经归档的会话，一份还停在「进行中」的旧内存副本不许把它写回去
        assertFalse(SessionDedupe.allowsWrite(ReviewSession.STATUS_FINISHED, ReviewSession.STATUS_ACTIVE));
        assertFalse(SessionDedupe.allowsWrite(ReviewSession.STATUS_ABANDONED, ReviewSession.STATUS_ACTIVE));
    }

    @Test
    public void allowsWrite_forwardProgressAlwaysAllowed() {
        assertTrue(SessionDedupe.allowsWrite(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_FINISHED));
        assertTrue(SessionDedupe.allowsWrite(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_ABANDONED));
        assertTrue(SessionDedupe.allowsWrite(ReviewSession.STATUS_ABANDONED, ReviewSession.STATUS_FINISHED));
        assertTrue(SessionDedupe.allowsWrite(ReviewSession.STATUS_FINISHED, ReviewSession.STATUS_FINISHED));
        assertTrue(SessionDedupe.allowsWrite(ReviewSession.STATUS_ACTIVE, ReviewSession.STATUS_ACTIVE));
    }

    @Test
    public void allowsWrite_noExistingFileIsAlwaysAllowed() {
        assertTrue(SessionDedupe.allowsWrite(null, ReviewSession.STATUS_ACTIVE));
        assertTrue(SessionDedupe.allowsWrite(null, ReviewSession.STATUS_FINISHED));
    }

    @Test
    public void onePerId_keepsArchivedOneOverActive() {
        List<ReviewSession> in = new ArrayList<>();
        in.add(session("a", ReviewSession.STATUS_ACTIVE, 100));
        in.add(session("b", ReviewSession.STATUS_FINISHED, 200));
        in.add(session("a", ReviewSession.STATUS_FINISHED, 100));   // 同 id 的归档副本

        List<ReviewSession> out = SessionDedupe.onePerId(in);
        assertEquals(2, out.size());
        assertEquals("a", out.get(0).id);
        assertEquals(ReviewSession.STATUS_FINISHED, out.get(0).status);
        assertEquals("b", out.get(1).id);
    }

    @Test
    public void onePerId_archivedCopyLaterInListStillWins() {
        List<ReviewSession> in = new ArrayList<>();
        in.add(session("a", ReviewSession.STATUS_FINISHED, 100));
        in.add(session("a", ReviewSession.STATUS_ACTIVE, 100));

        List<ReviewSession> out = SessionDedupe.onePerId(in);
        assertEquals(1, out.size());
        assertEquals(ReviewSession.STATUS_FINISHED, out.get(0).status);
    }

    @Test
    public void onePerId_skipsBrokenEntriesAndKeepsOrder() {
        List<ReviewSession> in = new ArrayList<>();
        in.add(null);
        in.add(session(null, ReviewSession.STATUS_FINISHED, 1));
        in.add(session("x", ReviewSession.STATUS_FINISHED, 3));
        in.add(session("y", ReviewSession.STATUS_ABANDONED, 2));

        List<ReviewSession> out = SessionDedupe.onePerId(in);
        assertEquals(2, out.size());
        assertEquals("x", out.get(0).id);
        assertEquals("y", out.get(1).id);
    }

    @Test
    public void onePerId_emptyInputIsEmpty() {
        assertTrue(SessionDedupe.onePerId(null).isEmpty());
        assertTrue(SessionDedupe.onePerId(new ArrayList<ReviewSession>()).isEmpty());
    }
}
