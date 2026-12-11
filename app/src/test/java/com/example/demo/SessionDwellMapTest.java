package com.example.demo;

import com.google.gson.Gson;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * 会话文件里各题累计的往返：退出复习重进、进程被杀重开靠这份快照接回本题计时。
 */
public class SessionDwellMapTest {

    @Test
    public void dwellMapSurvivesJsonRoundTrip() {
        ReviewSession s = new ReviewSession();
        s.id = "s1";
        s.bankId = "b1";
        s.bankName = "数学";
        s.startTime = 100L;
        s.totalElapsedMs = 90_000L;
        s.dwellMap = "q1=25000;q2=30000";

        Gson gson = new Gson();
        ReviewSession back = gson.fromJson(gson.toJson(s), ReviewSession.class);
        assertEquals("q1=25000;q2=30000", back.dwellMap);
        assertEquals(90_000L, back.totalElapsedMs);

        ReviewDwellTracker t = new ReviewDwellTracker();
        t.restore(back.dwellMap);
        t.begin("q2", 0, false);
        assertEquals(30_000, t.now(0));
    }

    @Test
    public void oldSessionWithoutDwellMapRestoresAsEmpty() {
        ReviewSession back = new Gson().fromJson("{\"id\":\"s1\",\"totalElapsedMs\":50000}",
                ReviewSession.class);
        assertNull(back.dwellMap);
        ReviewDwellTracker t = new ReviewDwellTracker();
        t.restore(back.dwellMap);
        t.begin("q1", 0, false);
        assertEquals(0, t.now(0));
    }
}
