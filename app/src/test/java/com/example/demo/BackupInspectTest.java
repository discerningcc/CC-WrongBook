package com.example.demo;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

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
     */    @Test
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

    /** 带清单的新包：三项标记按清单 + 实际条目判定，会话条数按 sessions/ 条目数 */
    @Test
    public void manifestDrivesOptionalFlags() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("backup.json"));
        zos.write("{\"version\":2,\"hasProgress\":false,\"hasCheckins\":true,\"hasSessions\":true}"
                .getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write("{\"name\":\"数学\",\"questions\":[{\"status\":\"S\"}]}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("checkins.json"));
        zos.write("{\"2026-11-29\":{}}".getBytes("UTF-8"));
        zos.closeEntry();
        for (String id : new String[]{"s1", "s2"}) {
            zos.putNextEntry(new ZipEntry("sessions/" + id + ".json"));
            zos.write("{\"id\":\"x\"}".getBytes("UTF-8"));
            zos.closeEntry();
        }
        zos.close();

        QuestionStorage.BackupInfo info = inspect(bos.toByteArray());
        assertEquals(false, info.hasProgress);
        assertEquals(true, info.hasCheckins);
        assertEquals(true, info.hasSessions);
        assertEquals(2, info.sessionCount);
    }

    /** 老包没有清单：按旧口径「带进度」，日历只看条目是否存在，会话一律不带 */
    @Test
    public void legacyPackDefaultsToFullProgress() throws Exception {
        String json = "{\"name\":\"旧包\",\"questions\":[{\"status\":\"A\"}]}";
        QuestionStorage.BackupInfo info = inspect(zipWith(json, 0, 0));
        assertEquals(true, info.hasProgress);
        assertEquals(false, info.hasCheckins);
        assertEquals(false, info.hasSessions);
        assertEquals(0, info.sessionCount);
    }

    /** 清单说有会话但包里一条 sessions/ 都没有：按实际条目算没有 */
    @Test
    public void manifestSessionsWithoutEntriesIsFalse() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("backup.json"));
        zos.write("{\"hasProgress\":true,\"hasSessions\":true}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write("{\"name\":\"空\",\"questions\":[]}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.close();

        QuestionStorage.BackupInfo info = inspect(bos.toByteArray());
        assertEquals(false, info.hasSessions);
        assertEquals(0, info.sessionCount);
    }

    /** 读取失败提示带上选中文件名：选错包时一眼能看出不是这个文件的问题 */
    @Test
    public void inspectFailureNamesPickedFile() {
        assertEquals("读取「未命名文档.zip」失败：不是有效的题库文件（缺少 questions.json）",
                QuestionStorage.describeInspectFailure("未命名文档.zip",
                        "不是有效的题库文件（缺少 questions.json）"));
    }

    /** 取不到文件名、或异常没有文案：提示仍然完整，不留空尾巴 */
    @Test
    public void inspectFailureFallsBackWithoutName() {
        assertEquals("读取备份失败：zip file is empty",
                QuestionStorage.describeInspectFailure(null, "zip file is empty"));
        assertEquals("读取备份失败：无法读取这个文件",
                QuestionStorage.describeInspectFailure("  ", ""));
        // 名称两端空白要去掉，避免出现「文件名 」这种尾巴
        assertEquals("读取「a.zip」失败：无法读取这个文件",
                QuestionStorage.describeInspectFailure(" a.zip ", null));
    }

    /** 0 字节包：不能把 zip file is empty 原文抛给用户，要说清「包是空的」 */
    @Test
    public void emptyZipFileSaysBackupIsEmpty() throws Exception {
        java.io.File f = java.io.File.createTempFile("empty", ".zip");
        try {
            assertEquals(0, f.length());
            try {
                QuestionStorage.inspectBackupFile(f);
                fail("0 字节应该在打开 zip 时就被拦下");
            } catch (Exception e) {
                assertEquals("备份包为空（选中了 0 字节或没有内容的文件）", e.getMessage());
            }
        } finally {
            f.delete();
        }
    }

    /** 不是 zip 的文件：也要落到中文口径，不露出底层英文异常 */
    @Test
    public void notAZipFileSaysCorrupt() throws Exception {
        java.io.File f = java.io.File.createTempFile("junk", ".zip");
        java.io.FileOutputStream fos = new java.io.FileOutputStream(f);
        fos.write("this is not a zip".getBytes("UTF-8"));
        fos.close();
        try {
            try {
                QuestionStorage.inspectBackupFile(f);
                fail("非 zip 应该被拦下");
            } catch (Exception e) {
                assertTrue(e.getMessage(), e.getMessage().startsWith("备份包"));
                assertEquals(false, e.getMessage().contains("zip file"));
            }
        } finally {
            f.delete();
        }
    }

    /** 常见底层英文消息到中文口径的映射 */
    @Test
    public void zipErrorTextMapsCommonMessages() {
        assertEquals("备份包为空（选中了 0 字节或没有内容的文件）",
                QuestionStorage.zipErrorText(new java.util.zip.ZipException("zip file is empty")));
        assertEquals("备份包不完整（可能没有导出完）",
                QuestionStorage.zipErrorText(new java.util.zip.ZipException("central directory is missing")));
        assertEquals("备份包已损坏或不是题库的 zip 文件",
                QuestionStorage.zipErrorText(new java.util.zip.ZipException("invalid entry size (expected 10)")));
        assertEquals("备份包读取失败，文件可能已损坏",
                QuestionStorage.zipErrorText(new java.io.IOException((String) null)));
    }

    /** 不带进度导出：等级回 E、斩题/收藏/抽查次数清零、更新时间落到导出时刻 */
    @Test
    public void stripProgressResetsQuestionState() {
        QuestionBank bank = new QuestionBank();
        bank.exportedAt = 1700000000000L;
        bank.questions = new java.util.ArrayList<>();
        Question q = new Question("题", "答");
        q.status = "S";
        q.excluded = true;
        q.favorite = true;
        q.encounterCount = 7;
        q.updateTime = 1600000000000L;
        bank.questions.add(q);

        QuestionStorage.stripProgress(bank);

        assertEquals("E", q.status);
        assertEquals(false, q.excluded);
        assertEquals(false, q.favorite);
        assertEquals(0, q.encounterCount);
        assertEquals(1700000000000L, q.updateTime);
    }

    /** 包里带进度、用户取消：实际不带进度，其余照旧 */
    @Test
    public void cancelProgressOnRichPack() {
        QuestionStorage.ImportPlan plan = QuestionStorage.resolveImportPlan(
                true, true, true, new QuestionStorage.ImportSelection(false, true, true));
        assertEquals(false, plan.progress);
        assertEquals(true, plan.checkins);
        assertEquals(true, plan.sessions);
    }

    /** 包里有日历、用户取消：这次完全不碰本机日历 */
    @Test
    public void cancelCheckinsOnRichPack() {
        QuestionStorage.ImportPlan plan = QuestionStorage.resolveImportPlan(
                true, true, true, new QuestionStorage.ImportSelection(true, false, true));
        assertEquals(true, plan.progress);
        assertEquals(false, plan.checkins);
        assertEquals(true, plan.sessions);
    }

    /** 包里有历史、用户取消：不并入会话，撤销也不会删会话 */
    @Test
    public void cancelSessionsOnRichPack() {
        QuestionStorage.ImportPlan plan = QuestionStorage.resolveImportPlan(
                true, true, true, new QuestionStorage.ImportSelection(true, true, false));
        assertEquals(true, plan.progress);
        assertEquals(true, plan.checkins);
        assertEquals(false, plan.sessions);
    }

    /** 包里没有的项，勾了也不会生效（界面上本来就是禁用态） */
    @Test
    public void missingItemsStayOffEvenIfChecked() {
        QuestionStorage.ImportPlan plan = QuestionStorage.resolveImportPlan(
                false, false, false, new QuestionStorage.ImportSelection(true, true, true));
        assertEquals(false, plan.progress);
        assertEquals(false, plan.checkins);
        assertEquals(false, plan.sessions);
    }

    /** selection 为 null 等价于全勾，保护老调用方 */
    @Test
    public void nullSelectionMeansEverythingInPack() {
        QuestionStorage.ImportPlan plan = QuestionStorage.resolveImportPlan(true, true, true, null);
        assertEquals(true, plan.progress);
        assertEquals(true, plan.checkins);
        assertEquals(true, plan.sessions);
    }

    /** 弹窗展示用的打卡天数按 checkins.json 顶层键数算 */
    @Test
    public void inspectCountsCheckinDays() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("backup.json"));
        zos.write("{\"hasProgress\":true,\"hasCheckins\":true}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write("{\"name\":\"数学\",\"questions\":[]}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("checkins.json"));
        zos.write("{\"2026-11-08\":{},\"2026-11-25\":{}}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.close();

        QuestionStorage.BackupInfo info = inspect(bos.toByteArray());
        assertEquals(true, info.hasCheckins);
        assertEquals(2, info.checkinCount);
        // 日期键要一起带出来，覆盖确认里才能算出「本机独有会丢哪几天」
        assertEquals(2, info.checkinDates.size());
        assertEquals("2026-11-08", info.checkinDates.get(0));
        assertEquals("2026-11-25", info.checkinDates.get(1));
    }

    @Test
    public void brokenCheckinTextYieldsNoDates() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ZipOutputStream zos = new ZipOutputStream(bos);
        zos.putNextEntry(new ZipEntry("questions.json"));
        zos.write("{\"name\":\"数学\",\"questions\":[]}".getBytes("UTF-8"));
        zos.closeEntry();
        zos.putNextEntry(new ZipEntry("checkins.json"));
        zos.write("not json".getBytes("UTF-8"));
        zos.closeEntry();
        zos.close();

        QuestionStorage.BackupInfo info = inspect(bos.toByteArray());
        assertEquals(0, info.checkinCount);
        assertTrue(info.checkinDates.isEmpty());
    }
}
