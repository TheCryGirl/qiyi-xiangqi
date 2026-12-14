import com.qiyi.board.vision.BoardReader;
import com.qiyi.board.assist.TemplateBoard;
import com.qiyi.board.assist.PositionTracker;
import com.qiyi.board.vision.TurnRing;
import com.qiyi.board.model.Piece;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Test fixtures only. Supply external images; never copy them into assets. */
public final class HybridSamples {
    private static final String[] EXPECTED={
        "RNBAKABNR/........./.C.....C./P.P.P.P.P/........./........./p.p.p.p.p/.c.....c./........./rnbakabnr",
        "RNBAKABNR/........./.C......./P.P.P.P.P/........./........./p.p.C.p.p/.c..c..../........./rnbakabnr",
        "R...KAB../....A..../....B..../...r....P/P...R..../......p../p.......p/bc......./....a..../r...kab..",
        "..bakab../........r/.cn..cn../p.p.p.p.p/.....r.../..PN.NP../P...P...P/.C..C..../.....R.../..BAKABR."
    };
    private static int cases,errors;
    private static void check(String name,int index,String actual,int unknown,boolean valid){
        cases++;
        String expected=EXPECTED[index].replace("/","");
        if(expected.equals(actual) && valid && unknown==0)return;
        errors++;
        System.out.printf("FAIL: %s sample=%d unknown=%d valid=%s ",name,index+1,unknown,valid);
        if(actual==null)System.out.print("rejected");
        else for(int i=0;i<90;i++)if(actual.charAt(i)!=expected.charAt(i))
            System.out.printf("%d:%c>%c ",i,expected.charAt(i),actual.charAt(i));
        System.out.println();
    }
    private static int[] resize(BufferedImage image,int w,int h){
        BufferedImage b=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=b.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image,0,0,w,h,null);g.dispose();return b.getRGB(0,0,w,h,null,0,w);
    }
    private static void verify(int[] pixels,int w,int h,int index,String name,float[] fixed){
        BoardReader.Result r=BoardReader.read(pixels,w,h,fixed);
        boolean valid=r.located && r.oriented && r.blackBottom==(index<3);
        if(name.equals("auto")) {
            Piece.Kind turn=TurnRing.detect(pixels,w,h,r.corners,r.blackBottom);
            if(turn!=(index==0?Piece.Kind.RED:Piece.Kind.BLACK))throw new AssertionError("ring: "+index+" at "+w+": "+turn);
        }
        if(index==3){
            PositionTracker t=new PositionTracker(Piece.Kind.BLACK,null);
            t.accept(r.cells,r.blackBottom,r.corners);
            valid&=t.accept(r.cells,r.blackBottom,r.corners)==PositionTracker.State.WAITING;
            PositionTracker live=new PositionTracker(Piece.Kind.BLACK,null);
            live.observe(r.cells,r.blackBottom,r.corners);
            valid&=live.observe(r.cells,r.blackBottom,r.corners).state==PositionTracker.State.WAITING;
            if(valid){
                String bad=r.cells.substring(0,41)+"p"+r.cells.substring(42);
                for(int k=0;k<3;k++)valid&=live.observe(bad,false,r.corners).state==PositionTracker.State.UNSTABLE;
                live.observeMissing("animation");
                live.observe(r.cells,false,r.corners);
                valid&=live.observe(r.cells,false,r.corners).state==PositionTracker.State.WAITING;
                valid&=live.game().protocolMoves().isEmpty();
                char[] capture=r.cells.toCharArray();capture[41]='.';capture[50]='r';
                live.observe(new String(capture),false,r.corners);
                valid&=live.observe(new String(capture),false,r.corners).state==PositionTracker.State.MY_TURN;
                valid&=live.game().protocolMoves().equals(java.util.Collections.singletonList("f5f4"));
            }
            if(name.equals("auto"))System.out.printf("lifted rook width=%d char=%c blackPawns=%d dubious=%d recoveredAndAdvanced=%b%n",
                    w,r.cells.charAt(41),r.cells.chars().filter(c->c=='p').count(),r.unknown(),valid);
        }
        if(r.problem()!=null)System.out.println(name+"-"+w+" "+r.problem()+" corners="+java.util.Arrays.toString(r.corners));
        check(name+"-"+w,index,r.cells,r.unknown(),valid);
    }
    public static void main(String[] args) throws Exception{
        if(args.length!=4)throw new IllegalArgumentException("Expected 4 images");
        BufferedImage[] images=new BufferedImage[4];
        for(int i=0;i<4;i++)images[i]=ImageIO.read(new File(args[i]));
        for(int w:new int[]{1280,900,800,720,640,480}){
            int h=Math.round(w*2844f/1280);float s=w/1280f;
            float[] corners={90*s,814*s,1190*s,2018*s};
            TemplateBoard template=null;
            for(int i=0;i<4;i++){
                int[] rgb=resize(images[i],w,h);
                verify(rgb,w,h,i,"auto",null);verify(rgb,w,h,i,"manual",corners);
                if(i==0)template=TemplateBoard.learn(rgb,w,h,corners,true);
                if(i==3)check("template-"+w,i,template.read(rgb,w,h),0,true);
                // Suppress the characteristic grey-green band and horizontal grid, keep faces intact.
                for(int k=0;k<rgb.length;k++){
                    int p=rgb[k],red=p>>16&255,g=p>>8&255,b=p&255;
                    if(Math.abs(red-g)<23 && g-b>=4 && g-b<48 && g>=112)rgb[k]=0xff526a89;
                }
                verify(rgb,w,h,i,"recolour",null);
            }
        }
        System.out.printf("Hybrid frames=%d errors=%d%n",cases,errors);
        System.out.println("Turn ring: all four screenshots at six widths matched");
        if(errors!=0)throw new AssertionError(errors+" hybrid fixtures failed");
    }
}
