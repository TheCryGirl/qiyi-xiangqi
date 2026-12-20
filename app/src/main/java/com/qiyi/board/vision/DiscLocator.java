package com.qiyi.board.vision;

import java.util.ArrayList;
import java.util.List;

/** Find round, inked wooden faces independently of the board background. Work on a small mask. */
final class DiscLocator {
    static final class Face {
        final float x, y, diameter;
        Face(float x,float y,float diameter){this.x=x;this.y=y;this.diameter=diameter;}
    }
    private static final int W=320;
    private final List<Face> faces=new ArrayList<>();
    private final int width,height;
    // Reuse the foreground detector's buffers on its one vision thread. No ARGB images are retained.
    private static final class Scratch {
        byte[] wood,mask;
        int[] queue;
        void prepare(int size){
            if(wood==null || wood.length!=size){
                wood=new byte[size];mask=new byte[size];queue=new int[size];
            }
        }
    }
    private static final ThreadLocal<Scratch> BUFFERS=ThreadLocal.withInitial(Scratch::new);
    private final float unit;

    DiscLocator(int[] rgb,int width,int height){
        this.width=width; this.height=height;unit=(float)width/W;
        if(height>width*5L || height<width*.72f)return;
        int rows=(int)(height/unit);
        Scratch scratch=BUFFERS.get();scratch.prepare(W*rows);
        byte[] wood=scratch.wood, mask=scratch.mask;
        java.util.Arrays.fill(wood,(byte)0);
        int coloured=0;
        for(int y=0;y<rows;y++){
            int offset=(int)(y*unit)*width;
            for(int x=0;x<W;x++){
                int p=rgb[offset+(int)(x*unit)],r=p>>16&255,g=p>>8&255;
                if(r>200 && r-(p&255)>51 && g>124 && r-g>10){wood[y*W+x]=1;coloured++;}
            }
        }
        extract(wood,mask,rgb,rows,false);
        if(faces.size()<8 && coloured>W*W/5){
            // On a wood-coloured board the usual dilation can bridge a piece's thin rim.
            // Look for disconnected inner faces before attempting to fill dark ink strokes.
            faces.clear();
            extract(wood,mask,rgb,rows,true);
        }
        if(faces.size()<8){
            // A thick stroke can cut a face into separate lobes. Only join bounded dark runs,
            // never bridge the light background between two neighbouring pieces.
            for(int y=0;y<rows;y++)for(int x=0;x<W;x++){
                int i=y*W+x;
                if(wood[i]==0 && ((rgb[(int)(y*unit)*width+(int)(x*unit)]>>8)&255)<104)wood[i]=2;
            }
            for(int y=0;y<rows;y++)fillStrokes(wood,y*W,W,1);
            for(int x=0;x<W;x++)fillStrokes(wood,x,rows,W);
            for(int i=0;i<wood.length;i++)if(wood[i]==2)wood[i]=0;
            faces.clear();extract(wood,mask,rgb,rows,false);
        }
    }
    private static void fillStrokes(byte[] wood,int base,int n,int jump){
        int start=-1;
        for(int i=0;i<n;i++){
            int v=wood[base+i*jump];
            if(v==2)continue;
            if(v==1 && start>=0 && i-start<=9){
                for(int j=start+1;j<i;j++)wood[base+j*jump]=1;
            }
            start=v==1?i:-1;
        }
    }
    private void extract(byte[] wood,byte[] mask,int[] rgb,int rows,boolean separate){
        // Bridge thin ink strokes, but keep neighbouring discs and highlights separate.
        for(int i=W+1;i<mask.length-W-1;i++){
            if(i%W==0 || i%W==W-1)continue;
            int n=wood[i-1]+wood[i]+wood[i+1]+wood[i-W-1]+wood[i-W]+wood[i-W+1]
                    +wood[i+W-1]+wood[i+W]+wood[i+W+1];
            if(separate ? wood[i]!=0 && n>=5 : n>=3)mask[i]=1;
        }
        int[] queue=BUFFERS.get().queue;
        for(int i=0;i<mask.length;i++)if(mask[i]!=0){
            int left=W,right=0,top=i/W,bottom=top,count=1;
            queue[0]=i;mask[i]=0;
            for(int j=0;j<count;j++){
                int k=queue[j];left=Math.min(left,k%W);right=Math.max(right,k%W);bottom=Math.max(bottom,k/W);
                if(mask[k+1]!=0){queue[count++]=k+1;mask[k+1]=0;}
                if(mask[k-1]!=0){queue[count++]=k-1;mask[k-1]=0;}
                if(mask[k+W]!=0){queue[count++]=k+W;mask[k+W]=0;}
                if(mask[k-W]!=0){queue[count++]=k-W;mask[k-W]=0;}
            }
            int w=right-left+1,h=bottom-top+1;
            if(w<20 || w>40 || h<20 || h>40 || h<w*.78f || h>w*1.24f || count<w*h*.33f || count>w*h*.85f)continue;
            float x=(left+right)*unit/2,y=(top+bottom)*unit/2;
            int ink=0;
            for(int v=-4;v<=4;v++)for(int u=-4;u<=4;u++){
                int px=(int)(x+u*w*unit*.07f),py=(int)(y+v*h*unit*.07f);
                if((rgb[py*width+px]>>8&255)<108)ink++;
            }
            if(ink>=10 && ink<74)faces.add(new Face(x,y,(w+h)*unit*.5f));
        }
    }

    /** Fit the 9x10 lattice using an outer-rank pair and horizontal extremes. Ignore off-grid UI. */
    float[] grid(){
        if(faces.size()<8 || faces.size()>65)return null;
        int best=0;float[] grid=null;
        for(Face a:faces)for(Face b:faces){
            float dy=(b.y-a.y)/9;
            if(dy<width*.075f || dy>width*.113f)continue;
            // Select the pair supported by the most faces instead of trusting the two extremes.
            for(Face left:faces){
                if(left.x>width-7.68f*dy || !fits(left,dy))continue;
                for(Face right:faces){
                    float dx=(right.x-left.x)/8;
                    if(dx<dy*.96f || dx>dy*1.105f || !fits(right,dy))continue;
                    int count=0,cols=0,rows=0;float error=0;
                    for(Face f:faces){
                        float x=(f.x-left.x)/dx,y=(f.y-a.y)/dy;
                        int col=Math.round(x),row=Math.round(y);
                        if(col<0 || col>8 || row<0 || row>9 || Math.abs(col-x)>.13f || Math.abs(row-y)>.13f || !fits(f,dy))continue;
                        count++;cols|=1<<col;rows|=1<<row;error+=Math.abs(col-x)+Math.abs(row-y);
                    }
                    if(count<8 || Integer.bitCount(cols)<4 || Integer.bitCount(rows)<4
                            || (rows&513)!=513 || (cols&257)!=257)continue;
                    int score=100*count-Math.round(100*error);
                    if(score>best){
                        best=score;
                        grid=new float[]{left.x,a.y+.035f*dy,right.x,b.y+.035f*dy};
                    }
                }
            }
        }
        if(grid!=null && (grid[3]>=height || grid[2]-grid[0]<128 || grid[3]-grid[1]<144))return null;
        return grid;
    }
    private static boolean fits(Face f,float pitch){return f.diameter>pitch*.75f && f.diameter<pitch*1.02f;}

    Face at(float x,float y,float dx,float dy){
        Face nearest=null;float distance=Float.MAX_VALUE;
        for(Face f:faces){
            float u=(f.x-x)/dx,v=(f.y-y)/dy;
            if(Math.abs(u)>.19f || v<-.47f || v>.14f || f.diameter<dy*.68f || f.diameter>dy*1.20f)continue;
            float d=u*u+v*v;
            if(d<distance){distance=d;nearest=f;}
        }
        return nearest;
    }
}
