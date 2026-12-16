using System;

public static class KilyaRig
{
    public static byte[] Pad(byte[] src, int sw, int sh, int dw, int dh, int ox, int oy)
    {
        byte[] d = new byte[dw*dh*4];
        for(int y=0;y<sh;y++) Buffer.BlockCopy(src,y*sw*4,d,((y+oy)*dw+ox)*4,sw*4);
        return d;
    }

    // Cross sections follow the integrated curved spine. Positive angles lean screen-right.
    private static double Smooth(double x) { x=Math.Max(0,Math.Min(1,x)); return x*x*(3-2*x); }
    private struct V { public double X,Y,U,W; public V(double x,double y,double u,double w) { X=x;Y=y;U=u;W=w; } }
    private static V Map(double x,int y,double pivotX,int pivotY,int ox,int oy,double[] xx,double[] yy,double[] cc,double[] ss)
    {
        int t=pivotY-y;
        double dx=x-pivotX;
        return new V(ox+pivotX+xx[t]+dx*cc[t],oy+pivotY-yy[t]+dx*ss[t],x,y);
    }
    private static void Sample(byte[] s,int w,int h,double x,double y,byte[] d,int k)
    {
        if(x<0||y<0||x>w-1||y>h-1) return;
        int x0=(int)x,y0=(int)y,x1=Math.Min(x0+1,w-1),y1=Math.Min(y0+1,h-1);
        double fx=x-x0,fy=y-y0;
        double q0=(1-fx)*(1-fy), q1=fx*(1-fy),q2=(1-fx)*fy,q3=fx*fy;
        int i0=(y0*w+x0)*4,i1=(y0*w+x1)*4,i2=(y1*w+x0)*4,i3=(y1*w+x1)*4;
        double a0=q0*s[i0+3],a1=q1*s[i1+3],a2=q2*s[i2+3],a3=q3*s[i3+3],a=a0+a1+a2+a3;
        if(a<0.5) return;
        d[k+3]=(byte)Math.Min(255,Math.Round(a));
        for(int c=0;c<3;c++) d[k+c]=(byte)Math.Max(0,Math.Min(255,Math.Round((a0*s[i0+c]+a1*s[i1+c]+a2*s[i2+c]+a3*s[i3+c])/a)));
    }
    private static void Triangle(byte[] s,int sw,int sh,byte[] d,int dw,int dh,V a,V b,V c,int fixedY)
    {
        double det=(b.Y-c.Y)*(a.X-c.X)+(c.X-b.X)*(a.Y-c.Y);
        if(Math.Abs(det)<1e-7) return;
        int xl=Math.Max(0,(int)Math.Floor(Math.Min(a.X,Math.Min(b.X,c.X))));
        int xr=Math.Min(dw-1,(int)Math.Ceiling(Math.Max(a.X,Math.Max(b.X,c.X))));
        int yl=Math.Max(0,(int)Math.Floor(Math.Min(a.Y,Math.Min(b.Y,c.Y))));
        int yr=Math.Min(Math.Min(dh-1,fixedY-1),(int)Math.Ceiling(Math.Max(a.Y,Math.Max(b.Y,c.Y))));
        for(int y=yl;y<=yr;y++) for(int x=xl;x<=xr;x++)
        {
            double f=((b.Y-c.Y)*(x-c.X)+(c.X-b.X)*(y-c.Y))/det;
            double g=((c.Y-a.Y)*(x-c.X)+(a.X-c.X)*(y-c.Y))/det;
            double h=1-f-g;
            if(f< -0.000001||g< -0.000001||h< -0.000001) continue;
            double u=f*a.U+g*b.U+h*c.U,v=f*a.W+g*b.W+h*c.W;
            Sample(s,sw,sh,u,v,d,(y*dw+x)*4);
        }
    }
    public static byte[] Pose(byte[] src,int sw,int sh,int dw,int dh,int ox,int oy,double pivotX,int pivotY,int transition,double degrees)
    {
        if(Math.Abs(degrees)<1e-10) return Pad(src,sw,sh,dw,dh,ox,oy);
        byte[] d=new byte[dw*dh*4];
        double[] xx=new double[pivotY+1],yy=new double[pivotY+1],cc=new double[pivotY+1],ss=new double[pivotY+1];
        double theta=degrees*Math.PI/180;
        cc[0]=1;
        for(int t=1;t<=pivotY;t++)
        {
            double phi=theta*Smooth(t/(double)transition);
            cc[t]=Math.Cos(phi); ss[t]=Math.Sin(phi);
            xx[t]=xx[t-1]+(ss[t-1]+ss[t])*0.5;
            yy[t]=yy[t-1]+(cc[t-1]+cc[t])*0.5;
        }
        const int dx=24,dy=12;
        for(int y=0;y<pivotY;y+=dy)
        {
            int y2=Math.Min(pivotY,y+dy);
            for(int x=0;x<sw-1;x+=dx)
            {
                int x2=Math.Min(sw-1,x+dx);
                V a=Map(x,y,pivotX,pivotY,ox,oy,xx,yy,cc,ss);
                V b=Map(x2,y,pivotX,pivotY,ox,oy,xx,yy,cc,ss);
                V c=Map(x2,y2,pivotX,pivotY,ox,oy,xx,yy,cc,ss);
                V e=Map(x,y2,pivotX,pivotY,ox,oy,xx,yy,cc,ss);
                Triangle(src,sw,sh,d,dw,dh,a,b,c,pivotY+oy);
                Triangle(src,sw,sh,d,dw,dh,a,c,e,pivotY+oy);
            }
        }
        // Hard constraint: all pixels on and below the anatomical hip anchor are byte-identical.
        for(int y=pivotY;y<sh;y++) Buffer.BlockCopy(src,y*sw*4,d,((y+oy)*dw+ox)*4,sw*4);
        return d;
    }
    public static long LowerMismatch(byte[] pose,byte[] neutral,int width,int height,int fixedY)
    {
        long n=0;for(int k=fixedY*width*4;k<pose.Length;k+=4)
            if(pose[k]!=neutral[k]||pose[k+1]!=neutral[k+1]||pose[k+2]!=neutral[k+2]||pose[k+3]!=neutral[k+3]) n++;
        return n;
    }
    // Visible alpha bounding box, with noise-resistant threshold.
    public static int[] Bounds(byte[] p,int w,int h)
    {
        int l=w,t=h,r=-1,b=-1;
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) if(p[(y*w+x)*4+3]>=64)
        {l=Math.Min(l,x);r=Math.Max(r,x);t=Math.Min(t,y);b=Math.Max(b,y);}
        return new int[]{l,t,r,b};
    }
}
