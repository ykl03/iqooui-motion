package dev.iqooui.motion;

import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import java.io.*;

/** Short MP4s are converted off the UI thread; system UI only sees bounded silent frames. */
final class ClipFrames extends Drawable implements Animatable {
    private static final int MAGIC = 0x414d4631; // AMF1, private slot format
    private static final int STEP = 100, MAX_FRAMES = 150, MAX_SIDE = 480;
    private final byte[][] frames;
    private final int width, height, duration;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final boolean loop;
    private boolean running, finished;
    private int pausedPhase;
    private long epoch;
    private int last = -1;
    private Bitmap bitmap;
    private final Runnable tick = this::invalidateSelf;

    static boolean isMp4(byte[] b) { return b.length >= 16 && b[4]=='f' && b[5]=='t' && b[6]=='y' && b[7]=='p'; }
    static boolean isClip(byte[] b) { return b.length >= 4 && b[0]=='A' && b[1]=='M' && b[2]=='F' && b[3]=='1'; }

    static byte[] convert(File mp4) throws IOException {
        try (MediaMetadataRetriever r = new MediaMetadataRetriever();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes)) {
            r.setDataSource(mp4.getAbsolutePath());
            int duration = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            int w = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h = Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            String rotate = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if ("90".equals(rotate) || "270".equals(rotate)) { int t = w; w = h; h = t; }
            if (duration < 200 || duration > MAX_FRAMES * STEP || w < 1 || h < 1 || w > 1920 || h > 1920)
                throw new IOException("MP4 须为 0.2–15 秒，长边不超过 1920 像素");
            double scale = Math.min(1d, (double) MAX_SIDE / Math.max(w, h));
            w = Math.max(1, (int)Math.round(w*scale)); h = Math.max(1, (int)Math.round(h*scale));
            int count = (duration + STEP - 1) / STEP;
            out.writeInt(MAGIC); out.writeInt(duration); out.writeInt(count);
            for (int i=0;i<count;i++) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("已取消");
                Bitmap frame = r.getScaledFrameAtTime(i * STEP * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, w, h);
                if (frame == null) throw new IOException("无法解码 MP4");
                try (ByteArrayOutputStream jpg = new ByteArrayOutputStream()) {
                    if (!frame.compress(Bitmap.CompressFormat.JPEG, 82, jpg)) throw new IOException("无法保存视频帧");
                    if (jpg.size() + 4 > Media.MAX_BYTES - bytes.size()) throw new IOException("视频帧超过 16 MiB");
                    out.writeInt(jpg.size()); jpg.writeTo(out);
                } finally { frame.recycle(); }
            }
            return bytes.toByteArray();
        }
    }

    ClipFrames(byte[] src, boolean loop) throws IOException {
        this.loop = loop;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(src))) {
            if (in.readInt() != MAGIC) throw new IOException("bad clip");
            duration = in.readInt(); int count = in.readInt();
            if (duration < 200 || duration > MAX_FRAMES*STEP || count != (duration+STEP-1)/STEP)
                throw new IOException("invalid clip timing");
            frames = new byte[count][];
            int w=0,h=0;
            for(int i=0;i<count;i++) {
                int n=in.readInt();
                if(n<4 || n>in.available()) throw new IOException("bad frame size");
                byte[] b=new byte[n]; in.readFully(b); frames[i]=b;
                BitmapFactory.Options opts=new BitmapFactory.Options(); opts.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(b,0,b.length,opts);
                if (!"image/jpeg".equals(opts.outMimeType) || opts.outWidth<1 || opts.outHeight<1
                        || opts.outWidth>MAX_SIDE || opts.outHeight>MAX_SIDE
                        || (i>0 && (w!=opts.outWidth || h!=opts.outHeight))) throw new IOException("invalid clip frame");
                w=opts.outWidth; h=opts.outHeight;
            }
            if (in.available()!=0) throw new IOException("trailing clip data");
            width=w; height=h;
        }
    }
    @Override public int getIntrinsicWidth(){return width;}
    @Override public int getIntrinsicHeight(){return height;}
    @Override public void draw(Canvas canvas) {
        long now=SystemClock.uptimeMillis();
        long elapsed = now - epoch;
        if (running && !loop && elapsed >= duration) { finished = true; running = false; }
        int phase = finished ? duration - 1 : running ? (int)(elapsed % duration) : pausedPhase;
        int index=phase/STEP;
        if (index!=last) { byte[] b=frames[index]; bitmap=BitmapFactory.decodeByteArray(b,0,b.length); last=index; }
        if(bitmap!=null) canvas.drawBitmap(bitmap,null,getBounds(),paint);
        if(running) { unscheduleSelf(tick); scheduleSelf(tick,now+Math.min(STEP-phase%STEP,duration-phase)); }
    }
    @Override public boolean isRunning(){return running;}
    @Override public void start(){if(!running && !finished){running=true;epoch=SystemClock.uptimeMillis()-pausedPhase;invalidateSelf();}}
    @Override public void stop(){
        if (running && !loop) {
            long elapsed = SystemClock.uptimeMillis() - epoch;
            finished = elapsed >= duration;
            pausedPhase = (int) Math.min(elapsed, duration - 1L);
        }
        running=false;unscheduleSelf(tick);
    }
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
