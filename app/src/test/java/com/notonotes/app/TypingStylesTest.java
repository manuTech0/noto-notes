package com.notonotes.app;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class TypingStylesTest {
    @Test public void switchingOffLeavesEarlierTextStyledAndNewTextNormal() {
        TypingStyles styles = new TypingStyles("");
        styles.replace(3, 0, 4, 21, -1);
        styles.replace(7, 0, 2, 0, -1);
        styles.replace(9, 0, 3, 0, 0);
        styles.replace(5, 0, 1, 0, 0);
        assertEquals("3,5,21,-1;6,8,21,-1;8,10,0,-1;", styles.encode());
        TypingStyles reopened = new TypingStyles(styles.encode());
        reopened.replace(5, 1, 0, 0, 0);
        assertEquals("3,7,21,-1;7,9,0,-1;", reopened.encode());
    }
}
