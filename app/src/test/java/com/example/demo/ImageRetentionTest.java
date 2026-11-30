package com.example.demo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public class ImageRetentionTest {

    private static final String BASE = new File(System.getProperty("java.io.tmpdir"), "retention").getAbsolutePath();

    private static String path(String name) {
        return new File(BASE, name).getAbsolutePath();
    }

    private static String canonical(String absolute) throws Exception {
        return new File(absolute).getCanonicalPath();
    }

    @Test
    public void releaseStitchedIgnoresNullAndEmpty() {
        assertFalse(ImageRetention.shouldReleaseStitched(null, Collections.singletonList(path("a.jpg"))));
        assertFalse(ImageRetention.shouldReleaseStitched("", Collections.singletonList(path("a.jpg"))));
    }

    @Test
    public void stitchedKeptWhileStillInList() {
        String s = path("stitched.jpg");
        List<String> list = Arrays.asList(path("a.jpg"), s);
        assertFalse(ImageRetention.shouldReleaseStitched(s, list));
    }

    @Test
    public void stitchedReleasedAfterUndo() {
        String s = path("stitched.jpg");
        List<String> list = Collections.singletonList(path("a.jpg"));
        assertTrue(ImageRetention.shouldReleaseStitched(s, list));
        assertTrue(ImageRetention.shouldReleaseStitched(s, null));
    }

    @Test
    public void retainedMergesCurrentAndPendingRemoved() {
        List<String> current = Arrays.asList(path("a.jpg"), path("b.jpg"));
        List<String> removed = Arrays.asList(path("c.jpg"));
        List<String> keep = ImageRetention.retained(current, removed);
        assertEquals(Arrays.asList(path("a.jpg"), path("b.jpg"), path("c.jpg")), keep);
    }

    @Test
    public void retainedDropsEmptyAndDuplicates() {
        List<String> current = Arrays.asList(path("a.jpg"), "", null, path("a.jpg"));
        List<String> removed = Arrays.asList(path("a.jpg"), path("b.jpg"), "");
        List<String> keep = ImageRetention.retained(current, removed);
        assertEquals(Arrays.asList(path("a.jpg"), path("b.jpg")), keep);
    }

    @Test
    public void retainedToleratesNullInputs() {
        assertTrue(ImageRetention.retained(null, null).isEmpty());
        assertEquals(Collections.singletonList(path("a.jpg")),
                ImageRetention.retained(null, Collections.singletonList(path("a.jpg"))));
    }

    @Test
    public void canonicalRefsMergeAllGroups() throws Exception {
        List<List<String>> groups = new ArrayList<>();
        groups.add(Arrays.asList(path("a.jpg"), path("b.jpg")));
        groups.add(Collections.singletonList(path("b.jpg")));
        groups.add(Arrays.asList((String) null, ""));
        groups.add(null);
        Set<String> refs = ImageRetention.canonicalRefs(groups);
        assertEquals(2, refs.size());
        assertTrue(refs.contains(canonical(path("a.jpg"))));
        assertTrue(refs.contains(canonical(path("b.jpg"))));
    }

    @Test
    public void isReferencedMatchesEquivalentPathSpelling() throws Exception {
        Set<String> refs = ImageRetention.canonicalRefs(
                Collections.singletonList(Collections.singletonList(BASE + "/sub/../a.jpg")));
        assertTrue(ImageRetention.isReferenced(refs, path("a.jpg")));
        assertFalse(ImageRetention.isReferenced(refs, path("other.jpg")));
    }

    @Test
    public void isReferencedRejectsEmptyInputs() {
        assertFalse(ImageRetention.isReferenced(null, path("a.jpg")));
        assertFalse(ImageRetention.isReferenced(Collections.emptySet(), path("a.jpg")));
        assertFalse(ImageRetention.isReferenced(ImageRetention.canonicalRefs(
                Collections.singletonList(Collections.singletonList(path("a.jpg")))), ""));
        assertFalse(ImageRetention.isReferenced(ImageRetention.canonicalRefs(
                Collections.singletonList(Collections.singletonList(path("a.jpg")))), null));
    }
}
