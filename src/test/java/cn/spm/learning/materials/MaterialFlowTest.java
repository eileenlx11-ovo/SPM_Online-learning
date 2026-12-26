package cn.spm.learning.materials;

import cn.spm.learning.TestAccounts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spm.storage-root=target/material-tests")
@ActiveProfiles("local")
@AutoConfigureMockMvc
@Transactional
class MaterialFlowTest {
    @Autowired MockMvc http;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper mapper;
    private TestAccounts admin, teacher, a, b;
    private static final String API = "/api/v1";
    private static final String PROGRESS = API + "/me/chapters/1101/progress";
    private static final String CHAPTER = API + "/chapters/1101/materials";
    private static final String FILE = API + "/files/";
    private static final String MATERIAL = API + "/materials/";
    private static final String LIBRARY = API + "/courses/1001/materials";

    @BeforeEach
    void actors() throws Exception {
        admin = TestAccounts.admin(http);
        teacher = admin.resetAndLogin(http, 2, "demo-teacher");
        a = admin.resetAndLogin(http, 101, "demo-a");
        b = admin.resetAndLogin(http, 102, "demo-b");
        db.update("INSERT INTO chapters(id,course_id,title,position_no) VALUES(1102,1001,'第二章',2),(1103,1002,'另一门课',1)");
    }

    private JsonNode request(TestAccounts actor, MockHttpServletRequestBuilder action, int expected) throws Exception {
        if (actor != null) action.session(actor.session()).header("X-CSRF-Token", actor.csrf());
        var result = http.perform(action).andExpect(status().is(expected)).andReturn().getResponse();
        return mapper.readTree(result.getContentAsByteArray()).path("data");
    }

    private MockMultipartFile upload(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "application/octet-stream", bytes);
    }

    private JsonNode progress(TestAccounts actor, String body, int expected) throws Exception {
        return request(actor, put(PROGRESS).contentType("application/json").content(body), expected);
    }

    private void download(TestAccounts user, long fileId, byte[] bytes) throws Exception {
        http.perform(get(FILE + fileId).session(user.session())).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(content().bytes(bytes));
    }

    private static byte[] document(String part, String xml) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(UTF_8));
            zip.putNextEntry(new ZipEntry(part));
            zip.write(xml.getBytes(UTF_8));
        }
        return bytes.toByteArray();
    }

    @Test
    void officePositionsFollowManualBreaksAndSlideOrderWithoutChangingTheOriginal() throws Exception {
        byte[] word = document("word/document.xml", """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body><w:p><w:r><w:t>甲</w:t><w:br/><w:br w:type="page"/><w:t>乙</w:t></w:r></w:p></w:body>
            </w:document>""");
        byte[] slides = document("ppt/presentation.xml", """
            <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
              <p:sldIdLst><p:sldId id="257"/><p:sldId id="256"/><p:sldId id="259"/></p:sldIdLst>
            </p:presentation>""");
        for (var part : new MockMultipartFile[]{upload("课堂讲义.DOCX",word),upload("估算.pptx",slides)}) {
            int count = part.getOriginalFilename().endsWith("DOCX") ? 2 : 3;
            var material = request(teacher, multipart(CHAPTER).file(part), 201);
            assertThat(material.path("pageCount").asInt()).isEqualTo(count);
            long id=material.get("id").asLong(), fileId=material.get("fileId").asLong();
            download(a,fileId,part.getBytes());
            request(null,get(FILE+fileId),401);
            request(admin,get(FILE+fileId),404);
            String body = "{\"lastMaterialId\":%d,\"fileId\":%d,\"lastPage\":%d}";
            progress(a,body.formatted(id,fileId,count+1),400);
            assertThat(progress(a,body.formatted(id,fileId,count),200).path("lastPage").asInt()).isEqualTo(count);
            db.update("UPDATE materials SET page_count=NULL WHERE id=?",id);
            progress(b,body.formatted(id,fileId,count-1),200);
            assertThat(request(a,get(PROGRESS),200).path("lastPage").asInt()).isEqualTo(count);
            assertThat(db.queryForObject("SELECT page_count FROM materials WHERE id=?", Integer.class,id)).isEqualTo(count);
        }
    }

    @Test
    void rejectInvalidOfficeMarkupAndExternalEntitiesBeforeStoring() throws Exception {
        int before = db.queryForObject("SELECT COUNT(*) FROM stored_files",Integer.class);
        for (String xml : new String[]{"<document>", "<bad/>",
                "<!DOCTYPE document [<!ENTITY x 'ignored'>]><document><body>&x;</body></document>"}) {
            request(teacher, multipart(CHAPTER).file(upload("损坏.docx",document("word/document.xml",xml))),400);
        }
        request(teacher, multipart(CHAPTER).file(upload("空白.pptx",
                document("ppt/presentation.xml","<presentation><sldIdLst/></presentation>"))),400);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM stored_files", Integer.class)).isEqualTo(before);
    }

    @Test
    void browseByChapterSearchLiteralNamesAndRespectMembership() throws Exception {
        var sections = request(a, get(LIBRARY), 200).path("chapters");
        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).at("/materials/0/pageCount").asInt()).isEqualTo(3);
        assertThat(sections.get(0).at("/progress/lastPage").asInt()).isEqualTo(3);
        assertThat(sections.get(1).path("materials")).isEmpty();
        assertThat(request(teacher,get(LIBRARY),200).at("/chapters/0/progress").isNull()).isTrue();
        assertThat(request(a,get(CHAPTER).param("q","分解结构.PDF"),200)).hasSize(1);
        assertThat(request(a,get(CHAPTER).param("q","%"),200)).isEmpty();
        assertThat(request(a,get(API+"/me/courses"),200)).hasSize(2);
        request(null, get(CHAPTER),401);
        request(null, get(FILE + 1301),401);
        request(admin, get(LIBRARY),403);
        request(a, get(FILE + 1303),404);
        db.update("DELETE FROM course_members WHERE course_id=1001 AND user_id=101");
        request(a, get(LIBRARY),403);
        request(a, get(FILE + 1301),404);
        request(a, get(PROGRESS),403);
        assertThat(request(a,get(API+"/me/courses"),200)).hasSize(1);
    }

    @Test
    void bundledCourseDocumentsMatchTheCatalogAndRespectAccessRules() throws Exception {
        var catalog=request(a,get(CHAPTER),200);
        assertThat(catalog).hasSize(3);
        for (var m : catalog) {
            String name=m.get("originalName").asText();
            long fileId=m.get("fileId").asLong();
            String resource="demo/materials/"+fileId+name.substring(name.lastIndexOf('.'));
            var bytes=new ClassPathResource(resource).getContentAsByteArray();
            var doc=MaterialDocument.read(upload(name,bytes));
            assertThat(m.get("contentType").asText()).isEqualTo(doc.type());
            assertThat(m.get("sizeBytes").asLong()).isEqualTo(bytes.length);
            assertThat(m.get("pageCount").asInt()).isEqualTo(doc.pages());
            download(a,fileId,bytes);
            request(null,get(FILE+fileId),401);
            http.perform(get("/"+resource)).andExpect(status().isNotFound());
        }
    }

    @Test
    void independentUploadsReplacementAndRemovalInvalidateOldLinks() throws Exception {
        var original = request(a,get(CHAPTER),200);
        var source = "第一份课件".getBytes(UTF_8);
        var other = "另一个章节".getBytes(UTF_8);
        var first = request(teacher, multipart(CHAPTER).file(upload("讲义.md",source)),201);
        var second = request(teacher, multipart(API + "/files").file(upload("讲义.md",other))
                .param("purpose","MATERIAL").param("chapterId","1102"),201);
        long id=first.get("id").asLong(), old=first.get("fileId").asLong(), another=second.get("fileId").asLong();
        assertThat(old).isNotEqualTo(another);
        download(a,old,source);
        download(a,another,other);
        request(a, delete(MATERIAL+id).param("fileId", ""+old),403);
        var pdf = new ClassPathResource("demo/materials/1301.pdf").getContentAsByteArray();
        var updated = request(teacher, multipart(HttpMethod.PUT,MATERIAL+id)
                .file(upload("新讲义.pdf",pdf)).param("fileId",""+old),200);
        long current = updated.get("fileId").asLong();
        assertThat(updated.path("pageCount").asInt()).isEqualTo(3);
        assertThat(updated.path("id").asLong()).isEqualTo(id);
        request(a,get(FILE+old),404);
        download(a,current,pdf);
        download(b,another,other);
        request(teacher,delete(MATERIAL+id).param("fileId",""+old),409);
        progress(b,"""
                {"completed":true,"studySeconds":18,"lastMaterialId":%d,"lastPage":2,"fileId":%d}
                """.formatted(id,current),200);
        request(teacher,delete(MATERIAL+id).param("fileId",""+current),200);
        request(a,get(FILE+current),404);
        request(teacher,get(FILE+current),404);
        assertThat(request(a,get(CHAPTER),200)).isEqualTo(original);
        var p = request(b,get(PROGRESS),200);
        assertThat(p.path("lastMaterialId").isNull()).isTrue();
        assertThat(p.path("studySeconds").asLong()).isEqualTo(18);
        assertThat(p.path("completed").asBoolean()).isTrue();
        assertThat(db.queryForList("SELECT action FROM audit_logs WHERE target_type='MATERIAL' AND target_id=? ORDER BY id",
                String.class,id)).containsExactly("PUBLISH","UPDATE","DELETE");
    }

    @Test
    void scrollFollowsTheStudentAndResetsOnPageChangeAndReplacement() throws Exception {
        var save = """
            {"lastMaterialId":1401,"lastPage":1,"fileId":1301,"lastScroll":%d}
            """;
        progress(b,save.formatted(10001),400);
        progress(b,save.formatted(-1),400);
        progress(b,"{\"lastScroll\":500}",400);
        assertThat(progress(b,save.formatted(4800),200).path("lastScroll").asInt()).isEqualTo(4800);
        assertThat(progress(b,"{\"completed\":true}",200).path("lastScroll").asInt()).isEqualTo(4800);
        assertThat(request(a,get(PROGRESS),200).path("lastScroll").asInt()).isZero();
        assertThat(progress(b,"{\"lastMaterialId\":1401,\"lastPage\":2}",200).path("lastScroll").asInt()).isZero();
        progress(b,save.formatted(10000),200);
        request(teacher,multipart(HttpMethod.PUT,MATERIAL+"1401").file(upload("更正版.md","改版".getBytes(UTF_8)))
                .param("fileId","1301"),200);
        assertThat(request(b,get(PROGRESS),200).path("lastScroll").asInt()).isZero();
    }

    @Test
    void repeatedSavesAreIdempotentAndStudentsKeepSeparatePositions() throws Exception {
        String page = """
             {"completed":true,"studySeconds":12,"lastMaterialId":1401,"lastPage":3,"revision":0,"fileId":1301}
             """;
        progress(b,page,200);
        assertThat(progress(b,page,200).path("studySeconds").asLong()).isEqualTo(12);
        progress(b,page.replace("12","18"),409);
        var again = TestAccounts.login(http,"demo-b");
        var saved=request(again,get(PROGRESS),200);
        assertThat(saved.path("lastPage").asInt()).isEqualTo(3);
        assertThat(request(a,get(PROGRESS),200).path("studySeconds").asLong()).isEqualTo(360);
        assertThat(progress(again,"{\"completed\":false}",200).path("studySeconds").asLong()).isEqualTo(12);
        progress(b,"{\"lastMaterialId\":1401,\"lastPage\":4}",400);
        progress(b,"{\"studySeconds\":-3}",400);
        progress(b,"{\"lastMaterialId\":1401,\"lastPage\":1,\"fileId\":9999}",409);
        request(b,put(API+"/me/chapters/1102/progress").contentType("application/json")
                .content("{\"lastMaterialId\":1401,\"lastPage\":2}"),400);
        progress(teacher,page,403);
        http.perform(put(PROGRESS).session(a.session()).contentType("application/json").content(page))
                .andExpect(status().isForbidden());
        request(teacher,multipart(HttpMethod.PUT,MATERIAL+"1401").file(upload("更正版.md","改版".getBytes(UTF_8)))
                .param("fileId","1301"),200);
        assertThat(request(a,get(PROGRESS),200).path("lastPage").isNull()).isTrue();
        progress(a,page,409);
    }

    @Test
    void badInputAndArchivedCoursesNeverWriteFilesOrProgress() throws Exception {
        int before=db.queryForObject("SELECT COUNT(*) FROM stored_files",Integer.class);
        var materials=db.queryForList("SELECT * FROM materials ORDER BY id");
        var progress=db.queryForList("SELECT * FROM learning_progress ORDER BY student_id,chapter_id");
        var file=upload("大纲.md","内容".getBytes(UTF_8));
        http.perform(multipart(CHAPTER).file(file).session(teacher.session())).andExpect(status().isForbidden());
        request(a,multipart(CHAPTER).file(file),403);
        request(teacher,multipart(CHAPTER).file(upload("空白.md",new byte[0])),400);
        for(String n : new String[]{"错误.pdf","错误.pptx","错误.docx","错误.doc","错误.ppt","不支持.exe"}) {
            request(teacher,multipart(CHAPTER).file(upload(n,"not a document".getBytes(UTF_8))),400);
        }
        request(teacher,multipart(CHAPTER).file(upload("坏文件.md",new byte[]{0,1,2})),400);
        db.update("UPDATE courses SET status='ARCHIVED' WHERE id=1001");
        request(teacher,multipart(CHAPTER).file(file),409);
        request(teacher,delete(MATERIAL+"1401").param("fileId","1301"),409);
        progress(a,"{\"completed\":false}",409);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM stored_files",Integer.class)).isEqualTo(before);
        assertThat(db.queryForList("SELECT * FROM materials ORDER BY id")).isEqualTo(materials);
        assertThat(db.queryForList("SELECT * FROM learning_progress ORDER BY student_id,chapter_id")).isEqualTo(progress);
    }
}
