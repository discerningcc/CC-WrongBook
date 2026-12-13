package com.example.demo;

/**
 * 导入画质三档：只决定「新导进来的图怎么落盘」，不改任何已有图片。
 * 纯常量与纯函数，不碰 Context 与文件系统，可宿主机单测。
 */
public final class ImageQuality {

    /** 标准：长边 1600、JPEG 88、16 位色（最省空间，和旧版一致） */
    public static final int STANDARD = 0;
    /** 高清：长边 2560、JPEG 92、24 位色（平板全屏刚好 1:1，默认） */
    public static final int HIGH = 1;
    /** 原图：有方向标记或超 4096 才重编码，否则原字节直存；必要时 JPEG 95 */
    public static final int ORIGINAL = 2;
    /** 新装默认档 */
    public static final int DEFAULT = HIGH;

    private ImageQuality() {
    }

    /** 非法值一律归到默认档，避免读坏偏好时算出 0 长边 */
    public static int normalize(int quality) {
        if (quality == STANDARD || quality == ORIGINAL) return quality;
        return HIGH;
    }

    /** 落盘长边上限（px） */
    public static int maxLongEdge(int quality) {
        switch (normalize(quality)) {
            case STANDARD:
                return 1600;
            case ORIGINAL:
                return 4096;
            default:
                return 2560;
        }
    }

    /** 需要重编码时用的 JPEG 质量 */
    public static int jpegQuality(int quality) {
        switch (normalize(quality)) {
            case STANDARD:
                return 88;
            case ORIGINAL:
                return 95;
            default:
                return 92;
        }
    }

    /** 解码时是否保留 24 位色；标准档为了省内存继续用 16 位 */
    public static boolean deepColor(int quality) {
        return normalize(quality) != STANDARD;
    }

    /** 原图档：尺寸不超上限且不需要转正时，直接原字节直存，一个像素都不重编码 */
    public static boolean preferRawCopy(int quality) {
        return normalize(quality) == ORIGINAL;
    }

    public static String label(int quality) {
        switch (normalize(quality)) {
            case STANDARD:
                return "标准";
            case ORIGINAL:
                return "原图";
            default:
                return "高清";
        }
    }

    public static String hint(int quality) {
        switch (normalize(quality)) {
            case STANDARD:
                return "长边压到 1600，文件最小，平板全屏会略软";
            case ORIGINAL:
                return "不改尺寸和压缩质量，仅超大图或需要转正时才处理；占空间最多";
            default:
                return "长边 2560，平板全屏 1:1，体积约为标准的 2-3 倍";
        }
    }
}
