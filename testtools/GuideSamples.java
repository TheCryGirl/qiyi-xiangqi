package com.qiyi.board.assist;

import com.qiyi.board.vision.BoardReader;
import java.awt.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Verify mapping, screen capture feedback and learned-board mode without shipping photos. */
public final class GuideSamples {
    private static final String[] EXPECTED={
        "RNBAKABNR/........./.C.....C./P.P.P.P.P/........./........./p.p.p.p.p/.c.....c./........./rnbakabnr",
        "RNBAKABNR/........./.C......./P.P.P.P.P/........./........./p.p.C.p.p/.c..c..../........./rnbakabnr",
        "R...KAB../....A..../....B..../...r....P/P...R..../......p../p.......p/bc......./....a..../r...kab.."};
    public static void main(String[] args) throws Exception {
        int failures=0;
        for(int w:new int[]{640,720,800,900}){
            int h=Math.round(w*2844f/1280);
            TemplateBoard custom=null;
            for(int i=0;i<3;i++){
                BufferedImage raw=ImageIO.read(new File(args[i]));
                BufferedImage b=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=b.createGraphics();g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(raw,0,0,w,h,null);
                int[] pixels=b.getRGB(0,0,w,h,null,0,w);
                BoardReader.Result grid=BoardReader.read(pixels,w,h,null);
                float[] corners=grid.corners;
                String expected=EXPECTED[i].replace("/", "");
                if(i==0)custom=TemplateBoard.learn(pixels,w,h,corners,true);
                String result=custom.read(pixels,w,h);
                if(!expected.equals(result)){
                    failures++;System.out.println("template mismatch: "+i+" "+w+" "+result);
                }
                ArrowGeometry arrow=ArrowGeometry.map("b9c7",true,corners,0,0);
                if(Math.abs(arrow.fromX-w*.823)>w*.02||Math.abs(arrow.toX-w*.715)>w*.02
                        || Math.abs(arrow.fromY-h*.71)>h*.01 ||Math.abs(arrow.toY-h*.615)>h*.01) throw new AssertionError("mapping");
                float dx=arrow.toX-arrow.fromX,dy=arrow.toY-arrow.fromY,len=(float)Math.hypot(dx,dy);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(i==1?new Color(255,120,0,191):new Color(0,183,159,191));
                g.setStroke(new BasicStroke(arrow.cell*.055f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.translate(arrow.fromX,arrow.fromY);g.rotate(Math.atan2(dy,dx));
                float radius=arrow.cell*.4f,tip=len-arrow.cell*.23f,base=tip-arrow.cell*.20f;
                g.draw(new java.awt.geom.Ellipse2D.Float(-radius,-radius,2*radius,2*radius));
                g.draw(new java.awt.geom.Line2D.Float(radius,0,tip,0));
                for(int sign:new int[]{-1,1}) g.draw(new java.awt.geom.Line2D.Float(base,sign*arrow.cell*.13f,tip,0));
                g.dispose();
                if(args.length==4 && i==0 && w==800) {
                    // Optional visual test, only the board; never write surrounding player information.
                    ImageIO.write(b.getSubimage(0,457,800,858),"png",new File(args[3]));
                }
                int[] overlay=b.getRGB(0,0,w,h,null,0,w);
                BoardReader.Result check=BoardReader.read(overlay,w,h,null);
                if(!expected.equals(custom.read(overlay,w,h))){failures++;System.out.println("custom arrow mismatch: "+i+" "+w);}
                if(!expected.equals(check.cells)||check.unknown()!=0) {
                    failures++;System.out.println("arrow mismatch: "+i+" "+w+" "+check.unknown()+" "+check.cells);
                }
                System.out.println("case="+i+" width="+w+" mapped=true learned="+expected.equals(result)+" overlay="+expected.equals(check.cells));
            }
        }
        if(failures>0)throw new AssertionError("failed="+failures);
        System.out.println("PASS 12 learned-board and 12 transparent-arrow fixtures");
    }
}
