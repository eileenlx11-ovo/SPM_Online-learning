package cn.spm.learning.assignments;

/** 文件元数据（对应 stored_files 一行）。表由 D 模块维护，作业模块只保存和读取 fileId。 */
public record StoredFileMeta(long id, long uploadedBy, String originalName, String storageKey, String contentType, long sizeBytes) {}
