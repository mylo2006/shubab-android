package shubab.ai
import java.io.*
import kotlin.math.*
import java.util.Locale
class CommandModel(input: InputStream) {
 private val vocab=HashMap<String,Int>(); private val idf:DoubleArray; private val labels:Array<String>; private val weights:Array<DoubleArray>; private val bias:DoubleArray; private val threshold:Double; private val margin:Double
 init { DataInputStream(BufferedInputStream(input)).use { f ->
 fun str():String { val b=ByteArray(f.readInt()); f.readFully(b); return String(b,Charsets.UTF_8) }
 val n=f.readInt(); repeat(n){vocab[str()]=f.readInt()}; idf=DoubleArray(n){f.readDouble()}; val k=f.readInt(); labels=Array(k){""}; bias=DoubleArray(k); weights=Array(k){DoubleArray(n)}; repeat(k){j->labels[j]=str();bias[j]=f.readDouble();repeat(n){i->weights[j][i]=f.readDouble()}};threshold=f.readDouble();margin=f.readDouble()
 } }
 data class Action(val intent:String,val score:Double,val value:Double?=null,val unit:String?=null)
 fun predict(raw:String):Action { val t=raw.lowercase(Locale.ROOT).replace(Regex("\\s+")," ").trim(); val chars=t.codePoints().toArray(); val counts=HashMap<Int,Int>(); for(n in 1..3) for(i in 0..(chars.size-n)){val k=vocab[String(chars,i,n)]?:continue;counts[k]=(counts[k]?:0)+1}; val x=counts.mapValues{(i,c)->(1+ln(c.toDouble()))*idf[i]}; val norm=sqrt(x.values.sumOf{it*it}).let{if(it==0.0)1.0 else it}; val z=DoubleArray(labels.size){j->bias[j]+x.entries.sumOf{(i,v)->weights[j][i]*v/norm}};val max=z.max();val e=z.map{exp(it-max)};val sum=e.sum();val p=e.map{it/sum};val order=p.indices.sortedByDescending{p[it]};val i=order[0];val j=order[1];val blocked=Regex("하지\\s*마|말고|않게|그리고|동시에|하지\\s*않|하지\\s*말|하지마|하지 말|말아|건들지|건드리지").containsMatchIn(t);return Action(if(!blocked&&p[i]>=threshold&&p[i]-p[j]>=margin)labels[i] else "unknown",round(p[i]*1000)/1000) }
 fun plan(text:String):List<Action>{if(Regex("하지\\s*마|말고|하지\\s*않|건드리지|결제|삭제|초기화").containsMatchIn(text))return emptyList();val num=Regex("([+-]?\\d+(?:\\.\\d+)?)\\s*(%|dB|BPM)",RegexOption.IGNORE_CASE);val out=mutableListOf<Action>();for(c in text.split(Regex("\\s*(?:,|그리고|동시에|하고\\s+|고\\s+)\\s*"))){if(c.isBlank())continue;val nums=num.findAll(c).toList();val r=predict(num.replace(c,""));if(r.intent=="unknown"||nums.size>1)return emptyList();if(nums.isEmpty()){out.add(r);continue};val v=nums[0].groupValues[1].toDouble();val u=nums[0].groupValues[2].lowercase(Locale.ROOT);if(!when(u){"%"->v in 0.0..100.0;"db"->v in -24.0..24.0;"bpm"->v in 30.0..300.0;else->false})return emptyList();out.add(r.copy(value=v,unit=u))};return out}
}
