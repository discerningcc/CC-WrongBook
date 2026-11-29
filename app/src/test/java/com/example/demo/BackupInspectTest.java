package com.example.demo;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;

/**
 * inspectBackup 的口径校验：导出的包是 deflate + data descriptor，
 * 条目尺寸必须在读完这条数据后才拿得到，否则 imageBytes 恒为 -1，空间守卫失效。
 */
public class BackupInspectTest {

    private static byte[] zipWith(String json, int imageA, int imageB) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write(json.getBytes("UTF-8"));
        zos.closeEntry();
        if (imageA > 0) {
            zos.putNextEntry(new ZipEntry("images/a.jpg"));
            zos.write(new byte[imageA]);
            zos.closeEntry();
        }
        if (imageB > 0) {
            zos.putNextEntry(new ZipEntry("images/b.jpg"));
            zos.write(new byte[imageB]);
            zos.closeEntry();
        }
        zos.close();
        return bos.toByteArray();
    }

    private static QuestionStorage.BackupInfo inspect(byte[] zip) throws Exception {
        InputStream is = new ByteArrayInputStream(zip);
        try {
            return QuestionStorage.inspectBackupStream(is);
        } finally {
            is.close();
        }
    }

    @Test
    public void deflatedEntriesReportRealBytes() throws Exception {
        String json = "{\"id\":\"b1\",\"name\":\"数学\",\"createdAt\":123,"
                + "\"questions\":[{\"contentImages\":[\"images/a.jpg\",\"images/b.jpg\"]}]}";
        QuestionStorage.BackupInfo info = inspect(zipWith(json, 700, 1300));

        assertEquals("b1", info.bankId);
        assertEquals("数学", info.name);
        assertEquals(1, info.questionCount);
        assertEquals(2, info.imageCount);
        // 旧实现在 closeEntry 之前取尺寸，这里会是 -1
        assertEquals(2000, info.imageBytes);
    }

    @Test
    public void missingImageEntriesNeedsNoReserve() throws Exception {
        String json = "{\"name\":\"x\",\"questions\":[{\"contentImages\":[\"images/c.jpg\"]}]}";
        QuestionStorage.BackupInfo info = inspect(zipWith(json, 0, 0));

        assertEquals(1, info.imageCount);
        // zip 里没有这张图，导入时也没有东西要解压
        assertEquals(0, info.imageBytes);
    }

    /**
     * 包里有图条目但内容为空：读完这条数据后尺寸是 0，不是「读不到」。
     * 这种情况没有任何图要解压，checkSpace 放行是对的，不能拿题数去估。
     */
    @Test
    public void emptyImageEntryNeedsNoReserve() throws Exception {
        String json = "{\"name\":\"y\",\"questions\":[{\"contentImages\":[\"images/a.jpg\"]}]}";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write(json.getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("images/a.jpg"));
        zos.closeEntry();   // 写一条 0 字节的图片条目
        zos.close();

        QuestionStorage.BackupInfo info = inspect(bos.toByteArray());
        assertEquals(1, info.imageCount);
        assertEquals(0, info.imageBytes);
    }
}
