package controller.plus

import org.junit.Assert.*
import org.junit.Test

class BluetoothGamepadReportTest {
 private fun bytes(vararg values:Int)=values.map{it.toByte()}.toByteArray()
 private fun encode(vararg pressed:Int):ByteArray=BluetoothGamepadReport.encode(DoubleArray(4),DoubleArray(16).apply{for(i in pressed)this[i]=1.0})
 private fun unsigned(report:ByteArray,index:Int)=report[index].toInt() and 255

 private data class Field(val offset:Int,val size:Int,val count:Int,val page:Int,val usages:List<Int>,val min:Int,val max:Int,val physicalMax:Int,val unit:Int,val flags:Int)
 // Parse HID short items independently: catch truncated items, leaked local usages,
 // unbalanced collections, wrong ranges/flags and mismatches with the wire payload.
 private fun fields():List<Field> {
  val data=BluetoothGamepadReport.descriptor;val result=mutableListOf<Field>();val usages=mutableListOf<Int>()
  var index=0;var depth=0;var bits=0;var page=0;var size=0;var count=0;var min=0;var max=0;var physicalMax=0;var unit=0;var id=0
  while(index<data.size){
   val prefix=unsigned(data,index++);assertNotEquals("Long item unexpectedly present",254,prefix)
   val length=when(prefix and 3){3->4;else->prefix and 3};assertTrue("Truncated HID item",index+length<=data.size)
   var value=0;repeat(length){value=value or (unsigned(data,index++) shl (it*8))}
   when((prefix ushr 2) and 3){
    0->{when(prefix ushr 4){
     8->{assertEquals(1,id);assertTrue(size>0&&count>0);assertTrue(max>=min);if(value and 1==0)assertEquals(count,usages.size);result.add(Field(bits,size,count,page,usages.toList(),min,max,physicalMax,unit,value));bits+=size*count}
     10->{assertEquals("Application collection",1,value);depth++}
     12->{depth--;assertTrue(depth>=0)}
     else->fail("Unexpected output/feature/main item: $prefix")
    };usages.clear()}
    1->when(prefix ushr 4){0->page=value;1->min=value;2->max=value;3->assertEquals(0,value);4->physicalMax=value;6->unit=value;7->size=value;8->{id=value;assertEquals(BluetoothGamepadReport.ID,id)};9->count=value;else->fail("Unexpected global item: $prefix")}
    2->{assertEquals("Explicit usage",0,prefix ushr 4);usages.add(value)}
    else->fail("Reserved item: $prefix")
   }
  }
  assertEquals(0,depth);assertEquals(BluetoothGamepadReport.SIZE*8,bits);assertEquals(6,result.size)
  return result
 }
 @Test fun descriptorDeclaresExactlyTheInputPayload(){
  val f=fields()
  assertEquals(Field(0,8,4,1,listOf(0x30,0x31,0x32,0x35),0,255,0,0,2),f[0])
  assertEquals(Field(32,8,2,2,listOf(0xc5,0xc4),0,255,0,0,2),f[1])
  assertEquals(Field(48,4,1,1,listOf(0x39),0,7,315,0x14,0x42),f[2])
  assertEquals(3,f[3].flags);assertEquals(4,f[3].size);assertEquals(0,f[3].unit);assertEquals(0,f[3].physicalMax)
  assertEquals(Field(56,1,11,9,listOf(1,2,4,5,7,8,11,12,13,14,15),0,1,0,0,2),f[4])
  assertEquals(67,f[5].offset);assertEquals(5,f[5].count);assertEquals(3,f[5].flags)
 }
 @Test fun neutralHasCenteredSticksReleasedTriggersAndNullHat(){
  assertArrayEquals(bytes(128,128,128,128,0,0,8,0,0),BluetoothGamepadReport.neutral())
  assertArrayEquals(BluetoothGamepadReport.neutral(),BluetoothGamepadReport.encode(doubleArrayOf(),doubleArrayOf()))
 }
 @Test fun eachW3cButtonReachesItsDeclaredBit(){
  val inputs=listOf(0,1,2,3,4,5,8,9,10,11);val bits=listOf(0,1,2,3,4,5,6,7,9,10)
  for((i,input)in inputs.withIndex()){
   val r=encode(input);assertEquals("Input $input",1 shl bits[i],unsigned(r,7) or (unsigned(r,8) shl 8));assertEquals(8,unsigned(r,6))
  }
  val all=BluetoothGamepadReport.encode(DoubleArray(4),DoubleArray(16){1.0})
  assertEquals(0xff,unsigned(all,7));assertEquals(6,unsigned(all,8)) // Home and all padding remain zero.
  assertEquals(0,unsigned(encode(6,7,12,13,14,15),7))
 }
 @Test fun buttonThresholdDoesNotTreatHalfPressureOrNanAsPressed(){
  val b=DoubleArray(16);b[0]=.5;b[1]=.5001;b[2]=Double.NaN;b[3]=-1.0
  assertEquals(2,unsigned(BluetoothGamepadReport.encode(DoubleArray(4),b),7))
 }
 @Test fun hatSupportsEveryDirectionAndCancelsOpposites(){
  val directions=listOf(intArrayOf(12),intArrayOf(12,15),intArrayOf(15),intArrayOf(13,15),intArrayOf(13),intArrayOf(13,14),intArrayOf(14),intArrayOf(12,14))
  directions.forEachIndexed{hat,pressed->assertEquals(hat,unsigned(encode(*pressed),6))}
  for(pressed in listOf(intArrayOf(),intArrayOf(12,13),intArrayOf(14,15),intArrayOf(12,13,14,15)))assertEquals(8,unsigned(encode(*pressed),6))
  assertEquals(2,unsigned(encode(12,13,15),6));assertEquals(0,unsigned(encode(12,14,15),6))
 }
 @Test fun axesAndTriggersScaleIndependently(){
  val b=DoubleArray(16);b[6]=.5;b[7]=1.0
  assertArrayEquals(bytes(0,255,64,191,128,255,8,0,0),BluetoothGamepadReport.encode(doubleArrayOf(-1.0,1.0,-.5,.5),b))
  b[6]=1.0;b[7]=0.0
  val r=BluetoothGamepadReport.encode(DoubleArray(4),b);assertEquals(255,unsigned(r,4));assertEquals(0,unsigned(r,5))
 }
 @Test fun outOfRangeAndNonFiniteValuesAreSafe(){
  val b=DoubleArray(16);b[6]=-4.0;b[7]=4.0
  assertArrayEquals(bytes(0,255,128,255,0,255,8,0,0),BluetoothGamepadReport.encode(doubleArrayOf(-2.0,2.0,Double.NaN,Double.POSITIVE_INFINITY),b))
  b[6]=Double.NaN;b[7]=Double.NEGATIVE_INFINITY
  val r=BluetoothGamepadReport.encode(doubleArrayOf(Double.NEGATIVE_INFINITY),b)
  assertEquals(0,unsigned(r,0));assertEquals(128,unsigned(r,1));assertEquals(0,unsigned(r,4));assertEquals(0,unsigned(r,5))
 }
}
