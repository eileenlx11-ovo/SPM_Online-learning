package cn.spm.learning.accounts;

/** 业务代码从服务端会话取得当前身份，不接受前端传入的本人编号。 */
public interface CurrentUser {
    long requireId();
    long requireAdmin();
    void requireCsrf(String token);
}
