package cn.spm.learning.assignments;

/**
 * 文件读写的对接端口。
 * 按分工，文件元数据与实际存储由 D 模块统一提供（POST /files、GET /files/{fileId}）。
 * D 的接口合入前由 LocalStoredFileGateway 临时实现；合入后把 D 的服务适配成本接口并设置
 * spm.files.local-fallback=false 即可替换，作业模块的业务代码不需要改动。
 */
public interface StoredFileGateway {

    enum Purpose { ASSIGNMENT, SUBMISSION }

    /** 仅供重新关联时校验，原有附件下载仍按已关联的业务记录授权。 */
    boolean belongsTo(StoredFileMeta meta, Purpose purpose, long courseId);

    /**
     * 保存文件内容并登记 stored_files 元数据。
     *
     * @param purpose 文件用途，取值 ASSIGNMENT（作业附件）或 SUBMISSION（学生提交）
     */
    StoredFileInfo store(long uploaderId, String originalName, String contentType, byte[] content,
                         Purpose purpose, long courseId);

    /** 按元数据读取原始字节；内容缺失时抛出 404。 */
    byte[] load(StoredFileMeta meta);

    /** 删除物理内容（用于覆盖提交后的旧文件清理），不存在时忽略。 */
    void deleteContent(String storageKey);
}
