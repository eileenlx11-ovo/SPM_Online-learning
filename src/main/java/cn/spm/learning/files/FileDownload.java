package cn.spm.learning.files;

/** 待下载的文件内容与响应头所需信息。 */
public record FileDownload(String originalName, String contentType, byte[] content) {}
