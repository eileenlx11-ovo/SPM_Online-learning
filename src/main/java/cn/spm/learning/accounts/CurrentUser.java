package cn.spm.learning.accounts;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** B 负责从服务端会话取得用户。业务代码不接受前端传入的本人编号。 */
public interface CurrentUser {
    long requireId();
}

@Component
@Profile("local")
class SampleStudent implements CurrentUser {
    @Override
    public long requireId() {
        return 101L;
    }
}
