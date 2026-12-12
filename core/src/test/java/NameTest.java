import cc.carm.lib.configuration.source.loader.PathGenerator;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NameTest {

    @Test
    public void convertsNamesWithoutSplittingAcronymsOrDigits() {
        assertEquals("love-games", PathGenerator.covertPathName("LoveGames"));
        assertEquals("easy-game", PathGenerator.covertPathName("EASY_GAME"));
        assertEquals("f", PathGenerator.covertPathName("F"));
        assertEquals("test123abc", PathGenerator.covertPathName("Test123ABC"));
        assertEquals("use-httpserver", PathGenerator.covertPathName("useHTTPServer"));
        assertEquals("-a--b-", PathGenerator.covertPathName("_A__B_"));
        assertEquals("ab.名称-c", PathGenerator.covertPathName("a=B.名称_C"));
        assertEquals("", PathGenerator.covertPathName(""));
    }

    @Test
    public void onlyAsciiSpacesCountAsBlankPaths() {
        assertTrue(PathGenerator.isBlank(null));
        assertTrue(PathGenerator.isBlank(""));
        assertTrue(PathGenerator.isBlank("   "));
        assertFalse(PathGenerator.isBlank(" \t "));
        assertFalse(PathGenerator.isBlank(" key "));
    }
}
