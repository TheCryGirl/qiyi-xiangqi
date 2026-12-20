import com.qiyi.board.vision.BoardReader;
import com.qiyi.board.assist.TemplateBoard;

import javax.imageio.ImageIO;
import java.io.File;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Local regression from one released preview. No image output or application dependency on AWT. */
public final class BackgroundSamples {
    private static final String BOARD="RNBAKABNR........."+".C.....C."+"P.P.P.P.P"+
            ".................."+"p.p.p.p.p"+".c.....c."+".........rnbakabnr";
    private static final int[] Y={51,136,217,300,385,469,551,635,721,806};
    private static final int W=800,H=858;
    // Manually marked faces in the existing crop. The classifier never sees these labels or masks.
    private static boolean[] mask(){
        boolean[] fixed=new boolean[W*H];
        for(int i=0;i<90;i++)if(BOARD.charAt(i)!='.'){
            int row=i/9, cx=Math.round(400+(i%9-4)*(86f+row*.13f)), cy=Y[row];
            for(int v=-42;v<=42;v++)for(int u=-42;u<=42;u++)if(u*u+v*v<=42*42)
                fixed[(cy+v)*W+cx+u]=true;
        }
        return fixed;
    }
    private static int clamp(int x){return Math.max(0,Math.min(255,x));}
    private static int[] theme(int[] source,boolean[] fixed,int colour){
        int[] pixels=source.clone();
        if(colour==0)return pixels;
        for(int i=0;i<pixels.length;i++)if(!fixed[i]){
            int light=((source[i]>>8)&255)-172;
            pixels[i]=0xff000000 | (clamp((colour>>16&255)+light)<<16)
                    | (clamp((colour>>8&255)+light)<<8) | clamp((colour&255)+light);
        }
        return pixels;
    }
    private static int[] textured(int[] src,boolean[] fixed,int colour,int amplitude,int w,int h,boolean extra){
        int[] pixels=theme(src,fixed,colour);
        if(amplitude!=0)for(int i=0;i<pixels.length;i++)if(!fixed[i]){
            int x=i%W,y=i/W,p=pixels[i];
            double grain=extra ? .6*Math.cos(.21*x+2*Math.sin(.06*y))+.4*(y*2.0/H-1)
                    :(Math.sin(.04*x+.09*y)+Math.cos(.07*y+.001*x)+Math.sin(.4*y+.07*x))/3;
            int offset=(int)(amplitude*grain);
            pixels[i]=0xff000000|clamp((p>>16&255)+offset)<<16|clamp((p>>8&255)+offset)<<8|clamp((p&255)+offset);
        }
        if(w==W)return pixels;
        BufferedImage input=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);
        BufferedImage out=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        input.setRGB(0,0,W,H,pixels,0,W);
        Graphics2D graphics=out.createGraphics();
        try{
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(input,0,0,w,h,null);
        }finally{graphics.dispose();}
        return out.getRGB(0,0,w,h,null,0,w);
    }
    private static char check(BoardReader.Result r){
        if(r.problem()!=null)return '-';
        return r.blackBottom && BOARD.equals(r.cells)?'+':'!';
    }
    private static void matrix(int[] src,boolean[] fixed,boolean extra){
        int checks=0,passed=0,wrong=0;
        int[] widths=extra?new int[]{600,760,960}:new int[]{800,720,640,900};
        int[] colours=extra?new int[]{0xe6aa5e,0xd3c6b5,0x526f65,0xa08089,0xc79450,0xf4d399,0x483539,0xd4b272,0xc0cfd0}
                :new int[]{0,0xeabb72,0xf1d8ab,0x364862,0x916550,0xd7a669,0xcba26e,0xc68f65,0xab8261,0x94705a,0xabadab};
        int[] grain=extra?new int[]{0,16,32}:new int[]{0,12,24,36};
        System.out.println("Triples = auto/manual/template. + exact, - rejected, ! wrong accepted. Grain = "+Arrays.toString(grain));
        for(int w:widths){
            int h=Math.round(w*H/(float)W);
            float[] box={55*w/(float)W,53*h/(float)H,745*w/(float)W,806*h/(float)H};
            TemplateBoard learned=TemplateBoard.learn(textured(src,fixed,0,0,w,h,extra),w,h,box,true);
            int[] ok=new int[3];
            for(int colour:colours){
                StringBuilder log=new StringBuilder();
                for(int amplitude:grain){
                    int[] p=textured(src,fixed,colour,amplitude,w,h,extra);
                    String cells=learned.read(p,w,h);
                    char[] result={check(BoardReader.read(p,w,h,null)),check(BoardReader.read(p,w,h,box)),
                            cells==null?'-':BOARD.equals(cells)?'+':'!'};
                    for(int i=0;i<result.length;i++){
                        checks++;
                        if(result[i]=='+'){ok[i]++;passed++;}
                        if(result[i]=='!')wrong++;
                    }
                    log.append(result).append(' ');
                }
                System.out.printf("width=%d colour=%06x %s%n",w,colour,log.toString().trim());
            }
            System.out.printf("width=%d auto=%d manual=%d template=%d%n",w,ok[0],ok[1],ok[2]);
        }
        System.out.printf("checks=%d exact=%d rejected=%d wrongAccepted=%d%n",checks,passed,checks-passed-wrong,wrong);
        if(checks!=passed)throw new AssertionError("Incomplete recognition");
    }
    public static void main(String[] args) throws Exception {
        BufferedImage preview=ImageIO.read(new File(args[0]));
        if(preview.getWidth()!=W || preview.getHeight()!=H)throw new AssertionError("Unexpected source");
        int[] src=preview.getRGB(0,0,W,H,null,0,W);
        boolean[] fixed=mask();
        if(args.length==2 && args[1].equals("--matrix")){matrix(src,fixed,false);return;}
        if(args.length==2 && args[1].equals("--extra")){matrix(src,fixed,true);return;}
        float[] box={55,53,745,806};
        TemplateBoard learned=TemplateBoard.learn(src,W,H,box,true);
        int failures=0;
        for(int colour:new int[]{0,0x364862,0xeabb72,0xf1d8ab,0x916550}){
            int[] pixels=theme(src,fixed,colour);
            for(float[] manual:new float[][]{null,box}){
                BoardReader.Result result=BoardReader.read(pixels,W,H,manual);
                boolean ok=result.blackBottom && BOARD.equals(result.cells) && result.problem()==null;
                System.out.printf("%06x %s ok=%s corners=%s unknown=%d %s%n",colour,
                        manual==null?"auto":"manual",ok,Arrays.toString(result.corners),result.unknown(),ok?"":result.cells);
                if(!ok)failures++;
            }
            String cells=learned.read(pixels,W,H);
            System.out.printf("%06x learned ok=%s %s%n",colour,BOARD.equals(cells),BOARD.equals(cells)?"":cells);
            if(!BOARD.equals(cells))failures++;
        }
        if(failures!=0)throw new AssertionError("failed checks: "+failures);
    }
}
