import com.ruisui.fangsong.core.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public class TraceProbe {
    public static void main(String[] a) throws Exception {
        File dir = new File(a[0]);
        File[] fs = dir.listFiles();
        Arrays.sort(fs, (x,y)->x.getName().compareTo(y.getName()));
        for (File f : fs) {
            if (!f.getName().endsWith(".pgm")) continue;
            byte[] data = Files.readAllBytes(f.toPath());
            // parse P5 header
            int pos=0; int[] vals=new int[3]; int c=0;
            pos=2;
            while (c<3) {
                while (pos<data.length && (data[pos]==' '||data[pos]=='\n'||data[pos]=='\r'||data[pos]=='\t')) pos++;
                int s=pos;
                while (pos<data.length && data[pos]>='0' && data[pos]<='9') pos++;
                vals[c++]=Integer.parseInt(new String(data,s,pos-s,"US-ASCII"));
            }
            if (data[pos]=='\r') pos++;
            if (data[pos]=='\n') pos++;
            int w=vals[0],h=vals[1];
            byte[] mask=new byte[w*h];
            for (int i=0;i<w*h && pos+i<data.length;i++) mask[i]=(byte)(data[pos+i]!=0?1:0);
            long t0=System.currentTimeMillis();
            try {
                List<List<Geom.Point>> lines=FormulaTracer.traceMask(mask,w,h);
                int pts=0; for (List<Geom.Point> l:lines) pts+=l.size();
                Geom.Box target=new Geom.Box(100,100,100+w,100+h);
                List<StrokeSpec> specs=FormulaTracer.toStrokeSpecs(lines,w,h,target,0xFF112233,5f);
                System.out.println(f.getName()+" "+w+"x"+h+" strokes="+lines.size()+" points="+pts+" specs="+specs.size()+" ms="+(System.currentTimeMillis()-t0));
            } catch (Throwable t) {
                System.out.println(f.getName()+" "+w+"x"+h+" FAIL "+t.getClass().getSimpleName()+": "+t.getMessage());
            }
        }
    }
}
