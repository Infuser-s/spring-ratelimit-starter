package in.infusers.library.ratelimit.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PathCanonicalizerTest {

    @ParameterizedTest
    @CsvSource({
            "/users/reset%2Dpassword, /users/reset-password",
            "/users/reset%2dpassword, /users/reset-password",
            "/%75sers/%34%32, /users/42",
            "/%2Eenv, /.env",
            "/users/jane%40example.com, /users/jane@example.com",
            "/users/jane%2Btag@example.com, /users/jane+tag@example.com",
            "/users;a=1/42;b, /users/42",
            "//users///42, /users/42"})
    void rewritesOtherSpellingsOfAPath(String raw, String expected) {
        assertThat(PathCanonicalizer.canonicalize(raw)).isEqualTo(expected);
    }

    // Decoding these would change where segments split, or put line breaks and markup into logs and alerts.
    @ParameterizedTest
    @ValueSource(strings = {
            "/a%2Fb", "/a%3Bb", "/a%3Fb", "/a%0D%0Ab", "/a%20b", "/a%3Cb", "/a%252Db", "/a%zz", "/a%2", "/caf%C3%A9"})
    void leavesOtherEscapesAsSent(String raw) {
        assertThat(PathCanonicalizer.canonicalize(raw)).isEqualTo(raw);
    }

    @Test
    void treatsAMissingPathAsEmpty() {
        assertThat(PathCanonicalizer.canonicalize(null)).isEmpty();
    }
}
