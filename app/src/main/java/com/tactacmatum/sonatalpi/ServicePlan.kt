package com.tactacmatum.sonatalpi

import org.json.JSONObject
import java.time.LocalDate
import java.util.Locale

// Advisory intervals for YF 2.0 LPG, Korean 2012–2015 manual summaries.
// Sources: https://charok.page/maintenance/hyundai/sonata-yf
// https://cario.kr/cars/hyundai/sonata/yf-pe?my=2013&tr=AT&wh=16
// Confirm the correct manual for VIN/usage. Inspections are not automatic replacements.
object ServicePlan {
    data class Rule(val id:String,val title:String,val km:Int,val months:Int,val pattern:String,val inspection:Boolean=false)
    val rules=listOf(
        Rule("oil","Мастило двигуна та масляний фільтр",10000,12,"(?:масл[оаи]|мастил[оаи]|олив[аиу])\\s+(?:двигун|мотор)|моторн[аоеі]\\s+(?:масл|мастил|олив)|масляний фільтр|масляного фільтр"),
        Rule("coolant","Охолоджувальна рідина",40000,24,"антифриз|охолоджувальн[аоїу]\\s+рідин|тосол"),
        Rule("brakefluid","Гальмівна рідина",40000,0,"гальмівн[аоїу]\\s+рідин|тормозн[аояу]\\s+(?:ріди|жидк)"),
        Rule("cabin","Фільтр салону",15000,0,"фільтр\\s+(?:повітряний\\s+)?салон|салонн[аийогоі]+\\s+фільтр"),
        Rule("air","Повітряний фільтр двигуна",40000,0,"повітрян[аийогоі]+\\s+фільтр\\s+двигун|фільтр\\s+повітря\\s+двигун"),
        Rule("plugs","Свічки запалювання",160000,0,"свічк|свеч[аи]"),
        Rule("lpgfilter","Огляд паливного фільтра LPG",60000,0,"газов[аийихіого]+\\s+фільтр|фільтр[аи]?\\s+(?:газ|lpg|lpi)|паливн[аийогоі]+\\s+фільтр\\s+(?:газ|lpg|lpi)",true),
        Rule("brakes","Огляд колодок і гальмівних дисків",10000,0,"колодк|гальмівн[аийихіого]+\\s+диск|тормозн[аыйихі]+\\s+диск",true),
        Rule("lpg","Перевірка герметичності системи LPI",20000,0,"(?:огляд|перевірка|діагностика)\\s+(?:герметичності\\s+)?(?:системи\\s+)?(?:lpg|lpi|газової системи)|герметичност[іи]\\s+(?:газ|lpg|lpi)",true),
        Rule("suspension","Огляд підвіски та рульового керування",10000,0,"(?:огляд|діагностика|перевірка)\\s+(?:підвіск|ходов|рульов)",true)
    )
    private fun normalized(s:String)=s.lowercase(Locale.ROOT).replace('’','\'')
    fun matches(row:JSONObject):List<Rule>{
        val name=normalized(row.optString("name"))
        if(name.contains("не замін")||name.contains("планується")||name.contains("потрібно замін"))return emptyList()
        val id=row.optString("planId")
        if(id.isNotBlank())return rules.filter{it.id==id}
        return rules.filter{Regex(it.pattern).containsMatchIn(name)}
    }
    private fun date(row:JSONObject)=runCatching{LocalDate.parse(row.optString("date"))}.getOrNull()
    private fun latest(rows:List<JSONObject>)=rows.filter{date(it)!=null}.maxWithOrNull(compareBy<JSONObject>{date(it)}.thenBy{it.optDouble("odo",0.0)})
    data class Entry(val rule:Rule?,val title:String,val last:JSONObject?,val km:Double,val months:Long,val custom:Boolean){
        fun nextKm():Double?=last?.optDouble("odo")?.takeIf{it.isFinite()&&it>=0&&km>0}?.plus(km)
        fun nextDate():LocalDate?=if(months>0&&last!=null)date(last)?.plusMonths(months) else null
        fun kmLeft(odo:Double?):Double?=if(odo!=null&&last!=null&&odo>=last.optDouble("odo",Double.POSITIVE_INFINITY))nextKm()?.minus(odo) else null
        fun daysLeft(today:LocalDate=LocalDate.now()):Long?=nextDate()?.let{java.time.temporal.ChronoUnit.DAYS.between(today,it)}
        fun urgency(odo:Double?):Int{
            val k=kmLeft(odo);val d=daysLeft()
            return when{last==null->2;k!=null&&k<=0||d!=null&&d<=0->0;k!=null&&k<=1000||d!=null&&d<=30->1;else->3}
        }
    }
    fun build(rows:List<JSONObject>):List<Entry>{
        val out=mutableListOf<Entry>()
        for(rule in rules){
            val last=latest(rows.filter{r->matches(r).any{it.id==rule.id}})
            val explicit=last!=null&&matches(last).size==1&&(last.optDouble("interval",0.0)>0||last.optLong("months",0)>0)
            out.add(Entry(rule,rule.title,last,if(explicit)last!!.optDouble("interval",0.0)else rule.km.toDouble(),if(explicit)last!!.optLong("months",0)else rule.months.toLong(),explicit))
        }
        rows.filter{matches(it).size!=1}.groupBy{normalized(it.optString("name")).trim()}.values.forEach{group->
            val last=latest(group)?:return@forEach
            val km=last.optDouble("interval",0.0);val months=last.optLong("months",0)
            if(km>0||months>0)out.add(Entry(null,last.optString("name"),last,km,months,true))
        }
        return out
    }
    fun scheduled(rows:List<JSONObject>):List<JSONObject> = build(rows).mapNotNull{e->
        val last=e.last?:return@mapNotNull null
        JSONObject(last.toString()).put("name",e.title).put("interval",e.km).put("months",e.months)
    }
}
