package com.example.demo;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 进度反馈的口径：百分比换算、字节文案，以及 ZipFile 读数与流式读数结果一致
 * （导入/检查改走 ZipFile 后，摘要不能因此漂移）。
 */
public class ProgressFeedbackTest {

    @Test
    public void percentClampsAndTreatsUnknownAsMinusOne() {
        assertEquals(-1, QuestionStorage.percentOf(3, 0));
        assertEquals(-1, QuestionStorage.percentOf(3, -1));
        assertEquals(0, QuestionStorage.percentOf(0, 100));
        assertEquals(50, QuestionStorage.percentOf(50, 100));
        assertEquals(100, QuestionStorage.percentOf(100, 100));
        // 条目尺寸缺失时累计字节可能超过预估总量，不能报成 120%
        assertEquals(100, QuestionStorage.percentOf(120, 100));
    }

    @Test
    public void sizeDetailDropsTotalWhenUnknown() {
        assertEquals("已读取 0 MB", QuestionStorage.sizeDetail("已读取", 0, -1));
        assertEquals("已读取 1.0 MB / 2.0 MB",
                QuestionStorage.sizeDetail("已读取", 1024 * 1024, 2 * 1024 * 1024));
        assertEquals("已解压 3.5 MB / 4.0 MB",
                QuestionStorage.sizeDetail("已解压", 3584 * 1024L, 4096 * 1024L));
    }

    @Test
    public void zipFileInspectMatchesStreamInspect() throws Exception {
        String json = "{\"id\":\"b1\",\"name\":\"数学\",\"exportedAt\":1,\"questions\":["
                + "{\"contentImages\":[\"images/a.jpg\",\"images/b.jpg\"]}]}";
        String checkins = "{\"2026-11-08\":{\"dateKey\":\"2026-11-08\",\"done\":13}}";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write(json.getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("checkins.json"));
        zos.write(checkins.getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("images/a.jpg"));
        zos.write(new byte[1000]);
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("images/b.jpg"));
        zos.write(new byte[24]);
        zos.closeEntry();
        zos.close();
        byte[] bytes = bos.toByteArray();

        QuestionStorage.BackupInfo fromStream =
                QuestionStorage.inspectBackupStream(new java.io.ByteArrayInputStream(bytes));

        File f = File.createTempFile("inspect", ".zip");
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(bytes);
        } finally {
            fos.close();
        }
        QuestionStorage.BackupInfo fromFile;
        try {
            fromFile = QuestionStorage.inspectBackupFile(f);
        } finally {
            f.delete();
        }

        assertEquals(fromStream.bankId, fromFile.bankId);
        assertEquals(fromStream.questionCount, fromFile.questionCount);
        assertEquals(fromStream.imageCount, fromFile.imageCount);
        assertEquals(fromStream.imageBytes, fromFile.imageBytes);
        assertEquals(1024, fromFile.imageBytes);
        assertEquals(1, fromFile.checkinCount);
        assertEquals("2026-11-08", fromFile.checkinDates.get(0));
        assertTrue(fromFile.hasCheckins);
    }
}
