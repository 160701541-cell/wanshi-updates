package com.wanshi.game.gate
import kotlin.math.ceil
/** 驿传镖局第一片纯函数 stage 未合入。里程以Travel步行分钟为单一真值。 */
object Courier {
    enum class Kind { PRIVATE, OFFICIAL, OFFICIAL_URGENT }
    fun privateDays(walkMin:Int):Int? = if(walkMin<=0) null else ceil(walkMin/180.0).toInt()
    fun officialMinutes(walkMin:Int, urgent:Boolean):Int? =
        if(walkMin<=0) null else if(urgent) walkMin/4 else walkMin/2
    // 私信费文: max(1,ceil(min/180)), 代写+1, 加急x3, 保价2%向上取整; 拒绝返回null不扣钱
    fun privateFee(walkMin:Int, scribe:Boolean, urgent:Boolean, declared:Int, silver:Int, samePlace:Boolean, recipientExists:Boolean):Int?{
        if(walkMin<=0||samePlace||!recipientExists||declared<0||silver<0) return null
        var fee=maxOf(1, ceil(walkMin/180.0).toInt())
        if(scribe) fee+=1
        if(urgent) fee*=3
        if(declared>0) fee+=ceil(declared*0.02).toInt()
        return if(silver<fee) null else fee
    }
    fun canOfficial(courtRank:Int, hasCredential:Boolean)= courtRank>=1||hasCredential
    // 驿马: 存量6, 公文/加急占1, 0则顺延半日; 私信不占
    fun dispatchDelayHalfDays(kind:Kind, horses:Int):Int? = when{
        horses<0||horses>6->null
        kind==Kind.PRIVATE->0
        horses==0->1
        else->0
    }
    fun canBorrowHorse(courtRank:Int, usedToday:Int)= courtRank>=1 && usedToday<1
    // 丢失率千分比
    fun lossPermille(kind:Kind, risk:Int):Int{
        val r=risk.coerceIn(0,90)
        return if(kind==Kind.PRIVATE) minOf(65,20+r/2) else minOf(27,5+r/4)
    }
    fun delayPermille(weatherRisk:Int)=100+weatherRisk.coerceAtLeast(0)*2
    // 镖银: max(5, 货值*(3%+ceil(min/180)%)) 封顶12%
    fun escortFee(value:Int, walkMin:Int):Int?{
        if(value<=0||walkMin<=0) return null
        val pct=3+ceil(walkMin/180.0).toInt()
        val raw=ceil(value*pct/100.0).toInt()
        return minOf(maxOf(5,raw), ceil(value*0.12).toInt().coerceAtLeast(5))
    }
    // 分成 20/40/40 随行平分, 余数归镖局守恒
    data class Split(val bureau:Int,val chief:Int,val eachEscort:Int)
    fun split(fee:Int, escorts:Int):Split?{
        if(fee<=0||escorts<=0) return null
        val chief=fee*40/100; val pool=fee*40/100; val each=pool/escorts
        return Split(fee-chief-each*escorts, chief, each)
    }
    fun payout(value:Int, insured:Boolean, bureauGold:Int):Int{
        if(value<=0||bureauGold<=0) return 0
        val due=if(insured) value else value*80/100
        return minOf(due,bureauGold)
    }
    // 劫镖隐患
    fun hazardDaily(h:Int, security:Int, guardPower:Int, value:Int):Int{
        var d=-1
        if(security<40) d+=2
        if(guardPower*10>=value && d>0) d=(d+1)/2 // 护卫够强积攒减半向上
        return (h+d).coerceIn(0,100)
    }
    fun hazardOnTrip(h:Int, value:Int, trips7d:Int):Int{
        var d=0; if(value>500) d+=5; if(trips7d>=3) d+=3
        return (h+d).coerceIn(0,100)
    }
    fun hazardState(h:Int)=when{ h>=80->"trigger"; h>=50->"omen"; else->"calm" }
    fun afterAmbush(h:Int, won:Boolean)= (h-40-(if(won)10 else 0)).coerceIn(0,100)
    fun banditPower(h:Int)=30+h.coerceIn(0,100)/2
}
