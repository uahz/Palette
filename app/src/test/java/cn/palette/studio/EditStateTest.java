package cn.palette.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class EditStateTest {
    @Test public void defaultImageIsNeutral() {
        assertArrayEquals(new int[15],new EditState().effective());
    }
    @Test public void styleIntensityDoesNotEraseManualAdjustments() {
        EditState s=new EditState();
        s.values[0]=17;s.values[9]=-12;
        for(int i=0;i<EditState.STYLES.length;i++) {
            s.style=i;s.tone=60;s.color=-28;
            s.strength=0;
            assertArrayEquals(s.values,s.effective());
            s.strength=100;
            assertFalse(java.util.Arrays.equals(s.values,s.effective()));
        }
    }
    @Test public void allParametersRespectTheirLimits() {
        for(int style=0;style<EditState.STYLES.length;style++){
            for(int polarity:new int[]{-1,1}) {
                EditState s=new EditState();
                s.style=style;s.color=s.tone=polarity*100;
                java.util.Arrays.fill(s.values,polarity*100);
                int[] v=s.effective();
                for(int i=0;i<v.length;i++) assertTrue(v[i]<101 && v[i]>=(i<11?-100:0));
            }
        }
    }
    @Test public void historyCapturesAnIndependentSnapshot() {
        EditState s=new EditState();s.values[3]=-19;s.filter=5;s.tone=23;s.left=.22f;
        EditState snapshot=new EditState(s);
        assertEquals(s,snapshot);
        assertEquals(s.hashCode(),snapshot.hashCode());
        s.values[3]=100;s.tone=4;
        assertNotEquals(s,snapshot);
        assertEquals(-19,snapshot.values[3]);
        assertEquals(23,snapshot.tone);
    }
    @Test public void lockedCropFollowsOrientation() {
        for(int i=1;i<EditState.ASPECTS.length;i++) {
            for(float photo:new float[]{.35f,.8f,1f,1.5f,4f}) {
                EditState s=new EditState();
                s.selectAspect(i,photo);
                for(int n=0;n<4;n++){
                    float aspect=(s.right-s.left)/(s.bottom-s.top)*((n%2==0)?photo:1f/photo);
                    assertEquals(s.ratio(),aspect,.00001f);
                    s.rotate();
                }
                assertEquals(0,s.turns);
                assertEquals(i,s.aspect);
            }
        }
    }
    @Test public void reflectionReversesRotation() {
        EditState s=new EditState();
        s.left=.125f;s.top=.25f;s.right=.75f;s.bottom=.875f;
        EditState before=new EditState(s);
        s.flip();s.rotate();s.flip();s.rotate();
        assertEquals(before,s);
    }
}
