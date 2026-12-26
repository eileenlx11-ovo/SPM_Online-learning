package cn.spm.learning.common;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class QuestionRulesTest {
    @Test
    void multipleRequiresTheExactSet() {
        var choices = List.of("甲","乙","丙");
        var key = QuestionRules.answerKey("MULTIPLE",choices,"c,a");
        assertThat(key).isEqualTo("A,C");
        for (String text : List.of("A,C","C,A","A","A,B","A,B,C","")) {
            QuestionRules.checkResponse("MULTIPLE",choices,text,true);
            assertThat(QuestionRules.correct("MULTIPLE",text,key)).isEqualTo(text.equals("A,C") || text.equals("C,A"));
        }
        for (String text : List.of("A,A","A,X","A,,C","A,C,",",","a,b","AB")) {
            assertThatThrownBy(() -> QuestionRules.checkResponse("MULTIPLE",choices,text,true))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void fillAllowsExplicitAlternativesAndWidthButDoesNotGuessMeaning() {
        String key = QuestionRules.answerKey("FILL",List.of()," WBS \r\n 工作分解结构 \n");
        assertThat(key).isEqualTo("WBS\n工作分解结构");
        for (String accepted : List.of("　ＷＢｓ　","wbs","工作分解结构")) {
            assertThat(QuestionRules.correct("FILL",accepted,key)).isTrue();
        }
        for (String rejected : List.of("W B S","WBS!","WBS\n工作分解结构","工作结构","")) {
            assertThat(QuestionRules.correct("FILL",rejected,key)).isFalse();
        }
        assertThat(QuestionRules.correct("FILL","m2","m²")).isFalse();
        assertThatThrownBy(() -> QuestionRules.answerKey("FILL",List.of(),"WBS\nｗｂｓ"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> QuestionRules.checkResponse("FILL",List.of(),"甲\n乙",true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
