package shubab.ai
import kotlin.math.*
object AudioAnalyzer {
 data class Result(val seconds:Double,val peakDb:Double,val rmsDb:Double,val crestDb:Double?,val nearFullScale:Long,val correlation:Double?,val bands:DoubleArray)
 fun analyze(x:FloatArray,sr:Int,channels:Int):Result {
 require(sr>=8000 && channels in 1..2 && x.isNotEmpty() && x.size%channels==0 && x.all{it.isFinite()})
 val frames=x.size/channels; var peak=0.0;var energy=0.0;var count=0L;var l=0.0;var r=0.0;var ll=0.0;var rr=0.0;var lr=0.0
 for(i in x.indices){val v=x[i].toDouble();peak=max(peak,abs(v));energy+=v*v;if(abs(v)>=.999)count++}
 if(channels==2) for(i in 0 until frames){val a=x[2*i].toDouble();val b=x[2*i+1].toDouble();l+=a;r+=b;ll+=a*a;rr+=b*b;lr+=a*b}
 val vl=ll-l*l/frames;val vr=rr-r*r/frames;val corr=if(channels==2&&vl>1e-15&&vr>1e-15)((lr-l*r/frames)/sqrt(vl*vr)).coerceIn(-1.0,1.0) else null
 var n=1;while(n*2<=min(4096,frames))n*=2;val bands=DoubleArray(6);var total=0.0;val edges=doubleArrayOf(20.0,60.0,250.0,2000.0,5000.0,10000.0,24000.0)
 if(n>=4){val re=DoubleArray(n);val im=DoubleArray(n);val hop=n/2;for(start in 0..frames-n step hop) for(c in 0 until channels){var mean=0.0;for(i in 0 until n)mean+=x[(start+i)*channels+c];mean/=n;for(i in 0 until n){re[i]=(x[(start+i)*channels+c]-mean)*(.5-.5*cos(2*PI*i/n));im[i]=0.0};fft(re,im);for(k in 0..n/2){val p=(re[k]*re[k]+im[k]*im[k])*(if(k==0||k==n/2)1 else 2);total+=p;val f=k.toDouble()*sr/n;for(b in bands.indices)if(f>=edges[b]&&f<edges[b+1])bands[b]+=p}}}
 if(total>0)for(b in bands.indices)bands[b]/=total
 fun db(v:Double)=20*log10(max(v,1e-12))
 val rms=sqrt(energy/x.size)
 return Result(frames.toDouble()/sr,db(peak),db(rms),if(rms>0)db(peak)-db(rms) else null,count,corr,bands)
 }
 private fun fft(a:DoubleArray,b:DoubleArray){val n=a.size;var j=0;for(i in 1 until n){var bit=n/2;while(j and bit !=0){j=j xor bit;bit=bit shr 1};j=j xor bit;if(i<j){val t=a[i];a[i]=a[j];a[j]=t}};var len=2;while(len<=n){for(s in 0 until n step len)for(k in 0 until len/2){val angle=-2*PI*k/len;val c=cos(angle);val d=sin(angle);val i=s+k;val h=i+len/2;val u=a[h]*c-b[h]*d;val v=a[h]*d+b[h]*c;a[h]=a[i]-u;b[h]=b[i]-v;a[i]+=u;b[i]+=v};len*=2}}
}
