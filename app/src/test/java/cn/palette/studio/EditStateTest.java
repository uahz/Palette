package cn.palette.studio;

import org.junit.Test;
import static org.junit.Assert.*;

public class EditStateTest {
    @Test public void defaultImageIsNeutral() {
        assertArrayEquals(new int[EditState.TOOLS.length],new EditState().effective());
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
    @Test public void hslBandsAreCopiedClampedAndCompared() {
        EditState s=new EditState();
        s.hsl[0]=45;s.hsl[23]=-80;
        EditState copy=new EditState(s);
        assertEquals(s,copy);
        assertEquals(s.hashCode(),copy.hashCode());
        assertTrue(s.hslChanged());
        s.hsl[0]=0;s.hsl[23]=0;
        assertNotEquals(s,copy);
        assertFalse(s.hslChanged());
        s.hsl[5]=500;s.hsl[6]=-500;
        int[] effective=s.effectiveHsl();
        assertEquals(24,effective.length);
        assertEquals(100,effective[5]);
        assertEquals(-100,effective[6]);
    }
    @Test public void presetsCopyColourWithoutCrop() {
        EditState s=new EditState();
        s.style=4;s.tone=22;s.color=-31;s.strength=65;s.filter=3;s.filterStrength=40;
        s.values[0]=12;s.values[16]=55;s.hsl[7]=-40;s.curve[2]=150;
        s.left=.1f;s.top=.2f;s.right=.9f;s.bottom=.8f;s.turns=1;s.mirror=true;s.aspect=2;
        EditState params=s.params();
        assertEquals(0,params.turns);assertEquals(0,params.aspect);assertFalse(params.mirror);
        assertEquals(0f,params.left,0f);assertEquals(1f,params.right,0f);
        EditState target=new EditState();
        target.left=.25f;target.right=.75f;
        target.applyParams(params);
        assertEquals(4,target.style);assertEquals(22,target.tone);assertEquals(-31,target.color);
        assertEquals(65,target.strength);assertEquals(3,target.filter);assertEquals(40,target.filterStrength);
        assertEquals(12,target.values[0]);assertEquals(55,target.values[16]);assertEquals(-40,target.hsl[7]);
        assertEquals(.25f,target.left,0f);assertEquals(.75f,target.right,0f);
    }
    @Test public void presetsRoundTripThroughJson() {
        EditState s=new EditState();
        s.style=7;s.tone=-18;s.color=44;s.strength=55;s.filter=6;s.filterStrength=70;
        for(int i=0;i<s.values.length;i++) s.values[i]=(i<11?-1:1)*(10+i*3);
        for(int i=0;i<s.hsl.length;i++) s.hsl[i]=(i%3==0?-30:20)+i;
        java.util.List<Presets.Preset> items=new java.util.ArrayList<>();
        items.add(new Presets.Preset("晨雾",s.params()));
        items.add(new Presets.Preset("夜色",new EditState()));
        String json=Presets.encode(items);
        java.util.List<Presets.Preset> back=Presets.decode(json);
        assertEquals(2,back.size());
        assertEquals("晨雾",back.get(0).name);
        assertEquals(s.params(),back.get(0).state);
        assertEquals("夜色",back.get(1).name);
        assertTrue(Presets.decode("not json").isEmpty());
        assertTrue(Presets.decode("").isEmpty());
    }
    @Test public void curveLutIsMonotoneAndSelective() {
        assertNull(Curves.lut(Curves.identity()));
        int[] master=Curves.identity();
        master[1]=40;master[2]=150;master[3]=220;
        byte[] lut=Curves.lut(master);
        assertNotNull(lut);
        assertEquals(1024,lut.length);
        int previous=-1;
        for(int v=0;v<256;v++){
            int r=lut[v*4]&255,g=lut[v*4+1]&255,b=lut[v*4+2]&255;
            assertEquals(255,lut[v*4+3]&255);
            assertTrue(r==g && g==b);
            assertTrue(r>=previous);
            previous=r;
        }
        assertEquals(0,lut[0]&255);
        assertEquals(255,lut[255*4]&255);
        assertEquals(150,lut[128*4]&255);
        int[] red=Curves.identity();
        red[5]=0;red[6]=32;red[7]=64;red[8]=96;red[9]=128;
        byte[] redLut=Curves.lut(red);
        assertEquals(64,redLut[128*4]&255);
        assertEquals(128,redLut[128*4+1]&255);
        assertEquals(128,redLut[128*4+2]&255);
        int[] flat=Curves.identity();
        for(int i=0;i<5;i++) flat[i]=128;
        byte[] flatLut=Curves.lut(flat);
        for(int v=0;v<256;v++) assertEquals(128,flatLut[v*4]&255);
    }
    @Test public void customAspectRatioFollowsRotation() {
        for (float photo : new float[]{.5f, .8f, 1.5f}) {
            EditState s = new EditState();
            s.customRatio = 5f / 4f;
            s.selectAspect(EditState.ASPECTS.length - 1, photo);
            for (int n = 0; n < 4; n++) {
                float aspect = (s.right - s.left) / (s.bottom - s.top) * ((n % 2 == 0) ? photo : 1f / photo);
                assertEquals(s.ratio(), aspect, .00001f);
                s.rotate();
            }
            assertEquals(0, s.turns);
            assertEquals(EditState.ASPECTS.length - 1, s.aspect);
            assertEquals(5f / 4f, s.customRatio, .00001f);
        }
    }
}