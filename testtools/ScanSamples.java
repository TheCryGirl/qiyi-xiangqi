import com.qiyi.board.vision.BoardReader;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/** Offline verification. Inputs are passed explicitly and are never copied into the APK. */
public class ScanSamples {
    private static final String[] ROWS = {
        "RNBAKABNR/........./.C.....C./P.P.P.P.P/........./........./p.p.p.p.p/.c.....c./........./rnbakabnr",
        "RNBAKABNR/........./.C......./P.P.P.P.P/........./........./p.p.C.p.p/.c..c..../........./rnbakabnr",
        "R...KAB../....A..../....B..../...r....P/P...R..../......p../p.......p/bc......./....a..../r...kab.."
    };
    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("Opening, selection and endgame photos required");
        int errors = 0;
        for (int i=0; i<3; i++) {
            BufferedImage image = ImageIO.read(new File(args[i]));
            // Simulate the other viewpoint by moving tiles, keeping glyphs upright.
            BufferedImage opposite = new BufferedImage(1280,2844,BufferedImage.TYPE_INT_RGB);
            Graphics2D mirror=opposite.createGraphics(); mirror.drawImage(image,0,0,null);
            for(int j=0;j<90;j++) {
                int x=Math.round(90+137.5f*(j%9)), y=Math.round(814+133.78f*(j/9));
                int tx=1280-x,ty=2832-y;
                mirror.drawImage(image,tx-69,ty-67,tx+69,ty+67,x-69,y-67,x+69,y+67,null);
            }
            mirror.dispose();
            BoardReader.Result red=BoardReader.read(opposite.getRGB(0,0,1280,2844,null,0,1280),1280,2844,
                    new float[]{90,814,1190,2018});
            String reversed=new StringBuilder(ROWS[i].replace("/", "")).reverse().toString();
            if(!red.oriented || red.blackBottom || !red.cells.equals(reversed)) {
                errors++; System.out.println("synthetic red side mismatch "+red.cells.replaceAll("(.{9})", "$1/"));
            }
            for (int size : new int[]{1280, 900, 640, 480, 720}) {
                int pad = size == 720 ? 43 : 0;
                int w = size + 2*pad, h = Math.round(size * image.getHeight() / (float) image.getWidth()) + 3*pad;
                BufferedImage sample = new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=sample.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(image,pad,pad,size,h-3*pad,null); g.dispose();
                long t=System.nanoTime();
                BoardReader.Result scan = BoardReader.read(sample.getRGB(0,0,w,h,null,0,w),w,h,null);
                String expected=ROWS[i].replace("/", "");
                int wrong=0;
                for(int j=0;j<90;j++) if(expected.charAt(j)!=scan.cells.charAt(j)) wrong++;
                System.out.printf("sample=%d width=%d wrong=%d unknown=%d blackBottom=%b ms=%d corners=%s%n",i+1,w,wrong,scan.unknown(),scan.blackBottom,(System.nanoTime()-t)/1000000,java.util.Arrays.toString(scan.corners));
                if (wrong!=0 || !scan.blackBottom || !scan.oriented || !scan.located) {
                    errors++;System.out.println(scan.cells.replaceAll("(.{9})", "$1/"));
                }
            }
        }
        if(errors!=0) throw new AssertionError(errors+" samples failed");
        System.out.println("PASS: 3 originals + 12 scaled/padded + 3 simulated opposite/manual grids; 1620 intersections matched");
    }
}
