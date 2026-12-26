package cn.spm.learning.materials;

import cn.spm.learning.accounts.CurrentUser;
import cn.spm.learning.common.ApiException;
import cn.spm.learning.files.StoredFiles;
import cn.spm.learning.platform.AuditLog;
import cn.spm.learning.platform.CourseAccess;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.spm.learning.materials.MaterialRepository.*;
import static cn.spm.learning.platform.AuditLog.*;

@Service
@Transactional(readOnly = true)
class MaterialService {
    record Section(long id, String title, int positionNo, List<Material> materials, Progress progress) {}
    record Library(long courseId, String readerBase, List<Section> chapters) {}
    record Save(Boolean completed, Long studySeconds, Long lastMaterialId, Integer lastPage, Integer lastScroll, Long fileId, Long revision) {}

    private final MaterialRepository repo;
    private final CurrentUser current;
    private final CourseAccess access;
    private final StoredFiles files;
    private final AuditLog audit;
    private final String readerBase;

    MaterialService(MaterialRepository repo, CurrentUser current, CourseAccess access, StoredFiles files, AuditLog audit,
                    @Value("${spm.pdfjs-version}") String version) {
        this.repo=repo;
        this.current=current;
        this.access=access;
        this.files=files;
        this.audit=audit;
        this.readerBase="/webjars/pdfjs-dist/" + version + "/";
    }

    Library library(long course) {
        long actor=current.requireId();
        boolean student=access.memberRole(actor,course,false).equals("STUDENT");
        var materials=repo.materials(course).stream().collect(Collectors.groupingBy(Material::chapterId));
        var saved=repo.progressForCourse(actor,course).stream()
                .collect(Collectors.toMap(Progress::chapterId, Function.identity()));
        var sections=repo.chapters(course).stream().map(c -> new Section(c.id(),c.title(),c.positionNo(),
                materials.getOrDefault(c.id(),List.of()),student ? saved.getOrDefault(c.id(),Progress.empty(c.id())) : null))
                .toList();
        return new Library(course,readerBase,sections);
    }

    List<Material> list(long chapter, String query) {
        long actor=current.requireId();
        access.memberRole(actor,repo.courseId(chapter),false);
        String key=query.strip().toLowerCase(Locale.ROOT);
        return repo.list(chapter).stream().filter(m -> m.originalName().toLowerCase(Locale.ROOT).contains(key)
                || m.title().toLowerCase(Locale.ROOT).contains(key)).toList();
    }

    private long writer(String token) {
        long actor=current.requireId();
        current.requireCsrf(token);
        return actor;
    }

    private long teacherCourse(long teacher, long chapter) {
        long course=repo.courseId(chapter);
        if (!access.memberRole(teacher,course,true).equals("TEACHER")) {
            throw ApiException.forbidden("只有任课教师可以维护课件");
        }
        return course;
    }

    private String title(String title, String name) {
        if (title == null) {
            int length=Math.min(name.lastIndexOf('.'),160);
            if (length>0 && Character.isHighSurrogate(name.charAt(length-1))) length--;
            title=name.substring(0,length);
        }
        if (title.isBlank() || title.strip().length()>160) throw ApiException.invalid("课件标题应为 1 至 160 个字符");
        return title.strip();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Material create(long chapter, MultipartFile file, String title, String token) {
        long teacher=writer(token);
        long course=teacherCourse(teacher,chapter);
        var doc=MaterialDocument.read(file);
        String label=title(title,doc.name());
        var saved=files.store(teacher,doc.name(),doc.type(),doc.bytes(), StoredFiles.Purpose.MATERIAL,course);
        long id=repo.insert(chapter,saved.fileId(),label,doc.pages());
        audit.record(teacher,Action.PUBLISH,Target.MATERIAL,id,true);
        return repo.material(id);
    }

    private Material requireVersion(long id, long fileId) {
        var old=repo.material(id);
        if (old.fileId()!=fileId) throw ApiException.conflict("课件已更新，请刷新后核对文件");
        return old;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Material update(long id, long fileId, MultipartFile file, String title, String token) {
        long teacher=writer(token);
        long course=teacherCourse(teacher,repo.chapterId(id));
        var old=requireVersion(id,fileId);
        if (file==null) {
            if (title==null) throw ApiException.invalid("请输入新标题或选择新文件");
            repo.update(id,fileId,title(title,old.originalName()),old.pageCount());
        } else {
            var doc=MaterialDocument.read(file);
            String label=title(title,doc.name());
            var saved=files.store(teacher,doc.name(),doc.type(),doc.bytes(), StoredFiles.Purpose.MATERIAL,course);
            repo.clearPositions(id);
            repo.update(id,saved.fileId(),label,doc.pages());
            files.release(old.fileId());
        }
        audit.record(teacher,Action.UPDATE,Target.MATERIAL,id,true);
        return repo.material(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    void delete(long id, long fileId, String token) {
        long teacher=writer(token);
        teacherCourse(teacher,repo.chapterId(id));
        requireVersion(id,fileId);
        repo.clearPositions(id);
        repo.delete(id);
        files.release(fileId);
        audit.record(teacher,Action.DELETE,Target.MATERIAL,id,true);
    }

    private void student(long actor, long chapter, boolean write) {
        if (!access.memberRole(actor,repo.courseId(chapter),write).equals("STUDENT")) {
            throw ApiException.forbidden("学习进度仅供学生本人使用");
        }
    }

    Progress progress(long chapter) {
        long actor=current.requireId();
        student(actor,chapter,false);
        return repo.progress(actor,chapter);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    Progress save(long chapter, Save input, String token) {
        long actor=writer(token);
        student(actor,chapter,true);
        var old=repo.progress(actor,chapter);
        if (input.studySeconds()!=null && (input.studySeconds()<0 || input.studySeconds()>Integer.MAX_VALUE)) {
            throw ApiException.invalid("请检查累计学习时长");
        }
        if (input.lastScroll()!=null && (input.lastScroll()<0 || input.lastScroll()>10000)) {
            throw ApiException.invalid("请检查页内阅读位置");
        }
        if (input.lastMaterialId()==null && (input.lastPage()!=null || input.lastScroll()!=null || input.fileId()!=null)) {
            throw ApiException.invalid("请指定阅读的课件");
        }
        Long material=old.lastMaterialId();
        Integer page=old.lastPage();
        int scroll=old.lastScroll();
        if (input.lastMaterialId()!=null) {
            var m=repo.list(chapter).stream().filter(item -> item.id()==input.lastMaterialId()).findFirst()
                    .orElseThrow(() -> ApiException.invalid("课件不属于该章节"));
            if (input.fileId()!=null && input.fileId()!=m.fileId()) {
                throw ApiException.conflict("课件已换版，请刷新后重新打开");
            }
            material=m.id();
            page=input.lastPage();
            Integer count=m.pageCount();
            if (page!=null && count==null && m.contentType().startsWith("application/vnd.openxmlformats-officedocument.")) {
                var meta=files.find(m.fileId()).orElseThrow(() -> ApiException.invalid("课件已不可用"));
                count=MaterialDocument.officePages(files.load(meta),m.contentType().endsWith(".document"));
                repo.recordPageCount(m.id(),m.fileId(),count);
            }
            if (page!=null && (page<1 || count==null || page>count)) {
                throw ApiException.invalid("请检查阅读位置是否在课件范围内");
            }
            if (page==null && count!=null) page=1;
            boolean same=Objects.equals(material,old.lastMaterialId()) && Objects.equals(page,old.lastPage());
            scroll=Objects.requireNonNullElse(input.lastScroll(),same ? old.lastScroll() : 0);
        }
        // 时长是本章的累计秒数。原样重试和较早的计时请求不会重复累加，也不能覆盖新位置。
        long seconds=Math.max(old.studySeconds(), Objects.requireNonNullElse(input.studySeconds(),0L));
        boolean completed=Objects.requireNonNullElse(input.completed(),old.completed());
        var next=new Progress(chapter,completed,seconds,material,page,scroll,old.revision(),old.updatedAt());
        if (old.equals(next)) return old;
        if (input.revision()!=null && input.revision()!=old.revision()) {
            throw ApiException.conflict("其他页面已更新本章进度，请刷新后继续");
        }
        repo.save(actor,next);
        return repo.progress(actor,chapter);
    }
}
