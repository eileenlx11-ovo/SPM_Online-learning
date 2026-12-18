package cn.spm.learning.assignments;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 本地演示文件的占位内容生成器。
 *
 * <p>样例数据（R__sample.sql）只为 stored_files 写入了元数据，storage_key 以 demo/ 开头，
 * 磁盘上并没有对应的文件，因此演示提交记录里的“作业.pdf”直接下载会提示“文件内容不存在或已被清理”。
 * 本机临时存储在找不到 demo/ 文件时，按元数据生成一份内容合法的单页 PDF；文件大小与元数据一致，
 * 便于演示下载、查看与批量打包。用户自己上传的文件不适用该规则，文件丢失时仍按原样报错。</p>
 */
final class DemoFileContent {
    private static final String DEMO_PREFIX = "demo/";
    private static final String PDF_CONTENT_TYPE = "application/pdf";

    private DemoFileContent() {
    }

    /** 不是演示样例文件，或不是 PDF 类型时返回 null，由调用方继续按“文件不存在”处理。 */
    static byte[] forMissingDemoFile(StoredFileMeta meta) {
        if (meta == null || meta.storageKey() == null || !meta.storageKey().startsWith(DEMO_PREFIX)) {
            return null;
        }
        if (meta.contentType() == null || !meta.contentType().toLowerCase(Locale.ROOT).startsWith(PDF_CONTENT_TYPE)) {
            return null;
        }
        String title = meta.storageKey().contains("submissions/") ? "Sample submission file" : "Sample course file";
        byte[] base = buildPdf(title, meta.storageKey(), 0);
        long target = meta.sizeBytes();
        if (target > base.length && target <= Integer.MAX_VALUE) {
            // 补齐注释会同时改变 startxref 的数字位数，因此按实际生成的长度迭代校正几次
            int padding = (int) (target - base.length);
            byte[] padded = base;
            for (int attempt = 0; attempt < 4 && padding >= 2; attempt++) {
                padded = buildPdf(title, meta.storageKey(), padding);
                if (padded.length == target) {
                    return padded;
                }
                padding += (int) (target - padded.length);
            }
        }
        return base;
    }

    /**
     * 生成一页只含英文说明文字的 PDF。padding 为正时在 xref 之前插入一个注释行，
     * 使文件总大小恰好等于元数据记录的 size_bytes；注释不改变各对象偏移，xref 仍按实际位置计算。
     */
    private static byte[] buildPdf(String title, String storageKey, int padding) {
        String content = "BT /F1 20 Tf 72 772 Td (" + escape(title) + ") Tj "
                + "0 -30 Td /F1 12 Tf (This file is generated automatically for local demo data.) Tj "
                + "0 -18 Td (Storage key: " + escape(storageKey) + ") Tj ET";
        byte[] stream = content.getBytes(StandardCharsets.US_ASCII);
        String[] objects = {
                "<< /Type /Catalog /Pages 2 0 R >>",
                "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] "
                        + "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
                "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
                "<< /Length " + stream.length + " >>\nstream\n" + content + "\nendstream"
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeAscii(out, "%PDF-1.4\n");
        int[] offsets = new int[objects.length];
        for (int i = 0; i < objects.length; i++) {
            offsets[i] = out.size();
            writeAscii(out, (i + 1) + " 0 obj\n" + objects[i] + "\nendobj\n");
        }
        if (padding >= 2) {
            writeAscii(out, "%");
            for (int i = 0; i < padding - 2; i++) {
                out.write(' ');
            }
            out.write('\n');
        }
        int xref = out.size();
        writeAscii(out, "xref\n0 " + (objects.length + 1) + "\n0000000000 65535 f \n");
        for (int offset : offsets) {
            writeAscii(out, String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        }
        writeAscii(out, "trailer\n<< /Size " + (objects.length + 1) + " /Root 1 0 R >>\n"
                + "startxref\n" + xref + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        out.write(bytes, 0, bytes.length);
    }

    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }
}
