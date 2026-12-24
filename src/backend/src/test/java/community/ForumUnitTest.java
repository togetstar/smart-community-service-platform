package community;

import community.common.ApiException;
import community.common.Digests;
import community.common.Inputs;
import community.post.PublishRequestHash;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;

class ForumUnitTest {
    @Test
    void canonicalHashUsesOrderedUtf8JsonAndPreservesBody() {
        String expected=Digests.sha256("[\"12\",\"测试\",\"原文 \",false]");
        assertThat(PublishRequestHash.calculate(12," 测试 ","原文 ",false)).isEqualTo(expected);
        assertThat(PublishRequestHash.calculate(12,"测试","原文",false)).isNotEqualTo(expected);
        assertThat(PublishRequestHash.calculate(13,"测试","原文 ",false)).isNotEqualTo(expected);
        assertThat(PublishRequestHash.calculate(12,"测试","原文 ",true)).isNotEqualTo(expected);
    }

    @Test
    void idValidationRejectsZeroNegativeOverflowAndNonDecimal() {
        assertThat(Inputs.id("9223372036854775807")).isEqualTo(Long.MAX_VALUE);
        for (String bad : List.of("0","-1","+1","1.0","abc","9223372036854775808","")) {
            assertThatThrownBy(() -> Inputs.id(bad)).isInstanceOf(ApiException.class);
        }
    }

    @Test
    void validatesTextTypeWhitespaceAndCodePointLength() {
        assertThat(Inputs.text("  你好  ",2,true)).isEqualTo("你好");
        assertThat(Inputs.text("  内容  ",6,false)).isEqualTo("  内容  ");
        assertThat(Inputs.text("😀",1,false)).isEqualTo("😀");
        assertThatThrownBy(() -> Inputs.text("　 ",20,false)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Inputs.text("你好",1,false)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Inputs.text(3,10,true)).isInstanceOf(ApiException.class);
    }

    @Test
    void validatesPagingAndComputesNextPage() {
        var paging=new Inputs.Paging(3,2);
        assertThat(paging.offset()).isEqualTo(4);
        assertThat(paging.limit()).isEqualTo(3);
        var result=paging.result(List.of("a","b","c"));
        assertThat(result.items()).containsExactly("a","b");
        assertThat(result.hasNext()).isTrue();
        assertThat(paging.result(List.of()).hasNext()).isFalse();
        assertThatThrownBy(() -> new Inputs.Paging(0,10)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> new Inputs.Paging(1,51)).isInstanceOf(ApiException.class);
    }

    @Test
    void rejectsUnrecognizedFieldsAndNonBooleanFlags() {
        Inputs.keys(Map.of("title","t"),Set.of("title","body"));
        assertThatThrownBy(() -> Inputs.keys(Map.of("authorId","99"),Set.of("title","body")))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Inputs.flag("false")).isInstanceOf(ApiException.class);
        assertThat(Inputs.flag(false)).isFalse();
    }
}
