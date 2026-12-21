package com.wanshi.game.gate

object SpaceApkSyncGate {
 enum class Decision { SYNCED, REJECT }
 data class Side(val versionCode:Int,val versionName:String,val commit:String,
  val logicHash:String,val assetHash:String,val paletteHash:String,
  val villageSeed:Long,val npcCount:Int,val questCount:Int,val itemCount:Int,
  val features:Set<String>,val updatedAtSec:Long)
 data class Frames(val day:Boolean,val night:Boolean,val rain:Boolean,val lookUpSky:Boolean,val npcInteract:Boolean)
 data class Result(val decision:Decision,val reasons:List<String>)
 private fun hex64(s:String)=s.length==64&&s.all{it in '0'..'9'||it in 'a'..'f'}
 fun check(space:Side,apk:Side,frames:Frames,nowSec:Long):Result{
  val r=mutableListOf<String>()
  if(space.versionCode<=0||apk.versionCode<=0) r+="versionCode须>0"
  if(space.versionCode!=apk.versionCode) r+="versionCode不一致 space=${space.versionCode} apk=${apk.versionCode}"
  if(space.versionName!=apk.versionName||!Regex("v\\d+\\.\\d+\\.\\d+").matches(apk.versionName)) r+="versionName不一致或格式错"
  if(space.commit.isBlank()||apk.commit.isBlank()) r+="commit为空不可核验"
  if(space.commit!=apk.commit) r+="commit不一致空间未同步到APK提交"
  for((n,h) in listOf("logic" to space.logicHash,"asset" to space.assetHash,"palette" to space.paletteHash))
    if(!hex64(h)) r+="space $n hash非64位小写hex"
  for((n,h) in listOf("logic" to apk.logicHash,"asset" to apk.assetHash,"palette" to apk.paletteHash))
    if(!hex64(h)) r+="apk $n hash非64位小写hex"
  if(space.logicHash!=apk.logicHash) r+="逻辑数值hash不一致"
  if(space.assetHash!=apk.assetHash) r+="资产hash不一致"
  if(space.paletteHash!=apk.paletteHash) r+="色板hash不一致拼贴风险"
  if(space.villageSeed!=apk.villageSeed) r+="村落种子不一致不是同一村"
  if(space.npcCount<0||apk.npcCount<0||space.questCount<0||apk.questCount<0||space.itemCount<0||apk.itemCount<0) r+="计数为负"
  if(space.npcCount!=apk.npcCount) r+="NPC数不一致"
  if(space.questCount!=apk.questCount) r+="任务数不一致"
  if(space.itemCount!=apk.itemCount) r+="物品数不一致"
  val onlySpace=space.features-apk.features; val onlyApk=apk.features-space.features
  if(onlySpace.isNotEmpty()) r+="空间独有未进APK:${onlySpace.sorted()}"
  if(onlyApk.isNotEmpty()) r+="APK独有空间未同步:${onlyApk.sorted()}"
  if(space.features.any{it.isBlank()}||apk.features.any{it.isBlank()}) r+="功能名空白"
  if(nowSec<=0||space.updatedAtSec<=0||apk.updatedAtSec<=0) r+="时间戳须>0"
  if(space.updatedAtSec>nowSec||apk.updatedAtSec>nowSec) r+="时间戳在未来"
  if(kotlin.math.abs(space.updatedAtSec-apk.updatedAtSec)>86400) r+="两边更新相差>24h疑过期"
  if(!frames.day) r+="缺白天帧"; if(!frames.night) r+="缺夜晚帧"
  if(!frames.rain) r+="缺雨天帧"; if(!frames.lookUpSky) r+="缺仰望天空帧"
  if(!frames.npcInteract) r+="缺NPC互动帧"
  return Result(if(r.isEmpty())Decision.SYNCED else Decision.REJECT,r)
 }
}
