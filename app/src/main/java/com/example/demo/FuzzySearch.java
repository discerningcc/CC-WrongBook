package com.example.demo;

import java.util.List;
import java.util.Locale;

/**
 * 题目列表搜索的模糊匹配：先精确子串，再逐级放宽（拼音首字母 → 子序列 → 容错 1~2 字）。
 * 每个关键词都要命中（AND），返回的总代价用来把「像的」排在精确结果后面、越像越靠前。
 * 纯 Java，不碰 Android：拼音转换由外部注入，JVM 单测才能跑。
 */
final class FuzzySearch {

    /** 拼音首字母提供方（Android 侧用 ICU，单测注入假实现） */
    interface Pinyin {
        /** 每个字的声母串，例如「三角形」→「sjx」；无法转换返回空串 */
        String initials(String text);
    }

    /** 不命中 */
    static final int NO_MATCH = -1;

    private FuzzySearch() {
    }

    /**
     * @param text   题干 + 答案（含 ID 也无妨：纯数字只认精确）
     * @param tokens 关键词（小写）；空表示不搜索
     * @return 0 = 全部关键词精确命中；&gt;0 = 相近命中的总代价（越小越近）；{@link #NO_MATCH} = 不命中
     */
    static int score(String text, List<String> tokens, Pinyin pinyin) {
        if (tokens == null || tokens.isEmpty()) return 0;
        if (text == null) return NO_MATCH;
        String hay = text.toLowerCase(Locale.ROOT);
        int total = 0;
        for (String token : tokens) {
            if (token == null || token.isEmpty()) continue;
            int one = tokenCost(hay, token.toLowerCase(Locale.ROOT), pinyin);
            if (one == NO_MATCH) return NO_MATCH;
            total += one;
        }
        return total;
    }

    /** 单个关键词取最便宜的那条命中路径：精确 0，拼音 100，子序列 20~36，容错 60/90 */
    private static int tokenCost(String hay, String token, Pinyin pinyin) {
        if (hay.contains(token)) return 0;
        // 题号这类纯数字只认精确：123 不该模糊到 1234
        if (isDigits(token)) return NO_MATCH;
        int best = NO_MATCH;
        if (isAsciiLetters(token)) {
            best = cheaper(best, pinyinCost(hay, token, pinyin));
        }
        best = cheaper(best, subsequenceCost(hay, token));
        best = cheaper(best, approxCost(hay, token));
        return best;
    }

    /** 关键词的字按顺序出现即可，跳过越多代价越大（最多加 16，免得被长题干拖到很后面） */
    private static int subsequenceCost(String hay, String token) {
        if (token.length() < 2) return NO_MATCH;
        int ti = 0;
        int first = -1;
        int last = -1;
        for (int i = 0; i < hay.length() && ti < token.length(); i++) {
            if (hay.charAt(i) == token.charAt(ti)) {
                if (first < 0) first = i;
                last = i;
                ti++;
            }
        }
        if (ti < token.length()) return NO_MATCH;
        int gaps = (last - first + 1) - token.length();
        return 20 + Math.min(gaps * 2, 16);
    }

    /**
     * 近似子串匹配：≥3 字容 1 处错，≥6 字容 2 处错。
     * 用「首行全 0」的编辑距离，等价于允许从题干任意位置起算的子串。
     */
    private static int approxCost(String hay, String token) {
        int allow = token.length() >= 6 ? 2 : (token.length() >= 3 ? 1 : 0);
        if (allow == 0) return NO_MATCH;
        int m = token.length();
        int n = hay.length();
        int[] prev = new int[n + 1];
        int[] cur = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = 0;   // 前缀可自由跳过
        for (int i = 1; i <= m; i++) {
            cur[0] = i;
            for (int j = 1; j <= n; j++) {
                int sub = token.charAt(i - 1) == hay.charAt(j - 1) ? 0 : 1;
                int v = Math.min(prev[j] + 1, cur[j - 1] + 1);
                cur[j] = Math.min(v, prev[j - 1] + sub);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        int best = Integer.MAX_VALUE;
        for (int j = 0; j <= n; j++) {
            if (prev[j] < best) best = prev[j];
        }
        if (best > allow) return NO_MATCH;
        return best == 1 ? 60 : 90;
    }

    /** 拼音首字母：只处理纯字母关键词，命中给固定代价，排在实体匹配之后 */
    private static int pinyinCost(String hay, String token, Pinyin pinyin) {
        if (pinyin == null) return NO_MATCH;
        String initials = pinyin.initials(hay);
        if (initials == null || initials.isEmpty()) return NO_MATCH;
        return initials.contains(token) ? 100 : NO_MATCH;
    }

    private static int cheaper(int a, int b) {
        if (a == NO_MATCH) return b;
        if (b == NO_MATCH) return a;
        return Math.min(a, b);
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static boolean isAsciiLetters(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return true;
    }
}
