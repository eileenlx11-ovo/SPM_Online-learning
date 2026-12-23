package cn.spm.learning.assignments;

/** 上传成功后返回给页面的文件信息，字段与接口约定中 /files 的返回一致。 */
public record StoredFileInfo(long fileId, String originalName, long sizeBytes, String contentType) {}
