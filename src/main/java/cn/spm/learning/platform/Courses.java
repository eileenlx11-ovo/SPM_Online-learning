package cn.spm.learning.platform;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

final class Courses {
    private Courses() {}

    enum Status { ACTIVE, ARCHIVED }

    record Teacher(@Positive long userId, @NotBlank @Size(max = 160) String responsibility) {}
    record Input(@Size(max = 160) String title, @Size(max = 10000) String description, Status status,
                 List<@NotNull @Valid Teacher> team, List<@NotNull @Positive Long> studentIds,
                 List<@NotBlank @Size(max = 160) String> chapters) {}

    record Summary(long id, String title, String description, Status status) {}
    record Instructor(long userId, String displayName, String responsibility) {}
    record Detail(long id, String title, String description, Status status, List<Instructor> team) {}
    record Roster(Detail course, List<Long> studentIds) {}
    record Chapter(long id, String title, int positionNo) {}
    record NewChapter(@NotBlank @Size(max = 160) String title) {}
}
