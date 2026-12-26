package cn.spm.learning.materials;

import cn.spm.learning.common.ApiException;
import cn.spm.learning.files.UploadRules;
import org.apache.pdfbox.Loader;
import org.springframework.web.multipart.MultipartFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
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
                    int count = officePages(bytes,word);
                    String kind = word ? "wordprocessingml.document" : "presentationml.presentation";
                    yield new MaterialDocument(name, "application/vnd.openxmlformats-officedocument." + kind, bytes, count);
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

    // 只解析正文索引，不落盘、不执行文档内的指令或加载它引用的资源。
    static int officePages(byte[] bytes, boolean word) {
        String expected = word ? "word/document.xml" : "ppt/presentation.xml";
        boolean manifest = false;
        var names = new HashSet<String>();
        var body = new ByteArrayOutputStream();
        long total = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (ZipEntry entry; (entry=zip.getNextEntry())!=null;) {
                String name = entry.getName();
                if (names.size() >= 10000 || !names.add(name)) throw invalidDocument();
                boolean isBody = expected.equals(name);
                int n;
                while ((n=zip.read(buffer))!=-1) {
                    total += n;
                    if (total > 256L*1024*1024) throw invalidDocument();
                    if (isBody) {
                        if (body.size()+n > 16*1024*1024) throw invalidDocument();
                        body.write(buffer,0,n);
                    }
                }
                manifest |= name.equals("[Content_Types].xml") && entry.getSize()>0;
            }
            if (!manifest || body.size()==0) throw invalidDocument();
            return countPages(body.toByteArray(),word);
        } catch (IOException | XMLStreamException | IllegalArgumentException ex) {
            throw invalidDocument();
        }
    }

    // 与浏览器一致，Word 只按正文的显式分页符分段，不猜测自动排版后的页码。
    private static int countPages(byte[] body, boolean word) throws XMLStreamException {
        var factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        var reader = factory.createXMLStreamReader(new ByteArrayInputStream(body));
        int depth = 0, hidden = 0, pages = 0;
        boolean inContent = false;
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.DTD) throw invalidDocument();
                if (event == XMLStreamConstants.END_ELEMENT) {
                    if (depth == 2) inContent = false;
                    if (depth == hidden) hidden = 0;
                    depth--;
                    continue;
                }
                if (event != XMLStreamConstants.START_ELEMENT) continue;
                String tag = reader.getLocalName();
                if (++depth > 128) throw invalidDocument();
                if (depth == 1 && !tag.equals(word ? "document" : "presentation")) throw invalidDocument();
                if (depth == 2 && tag.equals(word ? "body" : "sldIdLst")) {
                    inContent = true;
                    if (word) pages = 1;
                }
                if (!inContent || hidden!=0) continue;
                if (word) {
                    if (tag.equals("tbl") || tag.equals("drawing") || tag.equals("del") || tag.equals("pict")
                            || tag.equals("txbxContent") || tag.equals("AlternateContent")) hidden = depth;
                    if (tag.equals("br") && "page".equals(reader.getAttributeValue(reader.getNamespaceURI(),"type"))) pages++;
                } else if (depth == 3 && tag.equals("sldId")) {
                    pages++;
                }
            }
        } finally {
            reader.close();
        }
        if (pages < 1) throw invalidDocument();
        return pages;
    }
}
