package cn.spm.learning.materials;

import cn.spm.learning.common.ApiException;
import cn.spm.learning.files.UploadRules;
import org.apache.pdfbox.Loader;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

record MaterialDocument(String name, String type, byte[] bytes, Integer pages) {
    static MaterialDocument read(MultipartFile upload) {
        String name = UploadRules.safeOriginalName(upload.getOriginalFilename());
        if (upload.isEmpty() || upload.getSize() > UploadRules.MAX_SIZE) {
            throw ApiException.invalid("请上传非空且不超过 30 MB 的课件");
        }
        int dot = name.lastIndexOf('.');
        if (dot <= 0) throw ApiException.invalid("请保留文件名和扩展名");
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        try {
            byte[] bytes = upload.getBytes();
            return switch (ext) {
                case "pdf" -> {
                    try (var pdf = Loader.loadPDF(bytes)) {
                        if (pdf.isEncrypted() || pdf.getNumberOfPages() < 1) throw invalidDocument();
                        yield new MaterialDocument(name, "application/pdf", bytes, pdf.getNumberOfPages());
                    }
                }
                case "docx", "pptx" -> {
                    boolean word = ext.equals("docx");
                    requireOfficePackage(bytes, word ? "word/document.xml" : "ppt/presentation.xml");
                    String kind = word ? "wordprocessingml.document" : "presentationml.presentation";
                    yield new MaterialDocument(name, "application/vnd.openxmlformats-officedocument." + kind, bytes, null);
                }
                case "doc", "ppt" -> {
                    byte[] ole = {(byte)0xd0,(byte)0xcf,0x11,(byte)0xe0,(byte)0xa1,(byte)0xb1,0x1a,(byte)0xe1};
                    boolean word = ext.equals("doc");
                    String stream = word ? "WordDocument" : "PowerPoint Document";
                    if (bytes.length < 512 || !Arrays.equals(bytes,0,ole.length,ole,0,ole.length)
                            || !containsStream(bytes,stream)) throw invalidDocument();
                    yield new MaterialDocument(name, word ? "application/msword" : "application/vnd.ms-powerpoint", bytes, null);
                }
                case "md", "markdown" -> {
                    var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
                    if (text.chars().anyMatch(ch -> ch == 0) || text.chars().allMatch(Character::isWhitespace))
                        throw invalidDocument();
                    yield new MaterialDocument(name, "text/markdown", bytes, null);
                }
                default -> throw ApiException.invalid("课件支持 PDF、Word、PowerPoint 或 Markdown 文件");
            };
        } catch (IOException | IllegalArgumentException ex) {
            throw invalidDocument();
        }
    }

    private static ApiException invalidDocument() {
        return ApiException.invalid("无法读取课件，请检查文件格式、内容和加密设置");
    }

    private static boolean containsStream(byte[] bytes, String stream) {
        byte[] expected = (stream + "\0").getBytes(StandardCharsets.UTF_16LE);
        for (int off=512; off+128<=bytes.length; off+=128) {
            if (Arrays.equals(bytes,off,off+expected.length,expected,0,expected.length)) return true;
        }
        return false;
    }

    // 不解压到磁盘。限制实际解压量，避免把改了扩展名的压缩包当作课件。
    private static void requireOfficePackage(byte[] bytes, String expected) throws IOException {
        boolean manifest = false, body = false;
        int count = 0;
        long total = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry; (entry=zip.getNextEntry())!=null;) {
                if (++count > 10000) throw invalidDocument();
                int n;
                while ((n=zip.read(buffer))!=-1) {
                    total += n;
                    if (total > 256L*1024*1024) throw invalidDocument();
                }
                if (entry.getSize() <= 0) continue;
                manifest |= entry.getName().equals("[Content_Types].xml");
                body |= entry.getName().equals(expected);
                if (manifest && body) return;
            }
        }
        throw invalidDocument();
    }
}
