package cn.spm.learning.assignments;

/** 待下载的文件内容与响应头所需信息。 */
record FileDownload(String originalName, String contentType, byte[] content) {}
