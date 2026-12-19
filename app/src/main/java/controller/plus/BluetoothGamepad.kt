package controller.plus

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.bluetooth.*
import android.content.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.roundToInt

// Kept separate from the Android profile so the descriptor and encoder run on the JVM.
object BluetoothGamepadReport {
 const val ID=1
 const val SIZE=9
 /* Generic Desktop / Game Pad, not a vendor impersonation or an XInput device.
  * X/Y + Z/Rz follows Android's second-stick convention; Simulation Brake/Accelerator
  * becomes LTRIGGER/RTRIGGER via Linux ABS_BRAKE/ABS_GAS. SDL's Linux fallback handles
  * these axes. Explicit button usages 1,2,4,5,7,8,11..15 avoid Linux's C/Z/L2/R2 slots:
  * packed bits are A,B,X,Y,LB,RB,Back,Start,Home(always 0),L3,R3.
  * https://github.com/torvalds/linux/blob/master/drivers/hid/hid-input.c
  * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/data/keyboards/Generic.kl
  * https://github.com/libsdl-org/SDL/blob/main/src/joystick/linux/SDL_sysjoystick.c
  * SDL mappings elsewhere depend on the device GUID/database; no descriptor guarantees
  * automatic mapping on every host. Windows Raw Input and macOS HID can expose generic
  * controls, but Chrome's standard mappings are device-specific (raw indices can differ).
  * https://github.com/libsdl-org/SDL/blob/main/src/joystick/SDL_gamepad.c
  * https://github.com/chromium/chromium/blob/main/device/gamepad/raw_input_gamepad_device_win.cc
  * https://github.com/chromium/chromium/blob/main/device/gamepad/gamepad_device_mac.mm
  * https://github.com/chromium/chromium/blob/main/device/gamepad/gamepad_standard_mappings_mac.mm
  * https://github.com/chromium/chromium/blob/main/device/gamepad/gamepad_standard_mappings_linux.cc
  * https://learn.microsoft.com/en-us/windows/win32/xinput/xinput-and-directinput
  * Favor Android/SDL defaults without claiming Xbox compatibility; Steam/Chrome/macOS
  * may need manual mapping. No output/feature reports: generic rumble is not portable.
  */
 val descriptor:ByteArray get()=intArrayOf(
  0x05,0x01,0x09,0x05,0xa1,0x01,0x85,ID, // Game Pad application, report ID
  0x09,0x30,0x09,0x31,0x09,0x32,0x09,0x35, // X,Y,Z,Rz
  0x15,0x00,0x26,0xff,0x00,0x75,0x08,0x95,0x04,0x81,0x02,
  0x05,0x02,0x09,0xc5,0x09,0xc4,0x95,0x02,0x81,0x02, // Brake, Accelerator
  0x05,0x01,0x09,0x39,0x15,0x00,0x25,0x07, // Hat: 0..7 clockwise from up
  0x35,0x00,0x46,0x3b,0x01,0x65,0x14, // Physical 0..315 degrees
  0x75,0x04,0x95,0x01,0x81,0x42, // Data, Variable, Absolute, Null State (8)
  0x65,0x00,0x35,0x00,0x45,0x00,0x81,0x03, // Clear units/range; 4 padding bits
  0x05,0x09,0x09,0x01,0x09,0x02,0x09,0x04,0x09,0x05,0x09,0x07,0x09,0x08,
  0x09,0x0b,0x09,0x0c,0x09,0x0d,0x09,0x0e,0x09,0x0f,
  0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x0b,0x81,0x02,
  0x95,0x05,0x81,0x03,0xc0 // 5 padding bits; end application
 ).map{it.toByte()}.toByteArray()

 fun encode(axes:DoubleArray,buttons:DoubleArray):ByteArray {
  fun value(values:DoubleArray,i:Int)=values.getOrElse(i){0.0}.let{if(it.isNaN())0.0 else it}
  fun down(i:Int)=value(buttons,i)>.5
  val report=ByteArray(SIZE)
  for(i in 0..3)report[i]=((value(axes,i).coerceIn(-1.0,1.0)+1)*127.5).roundToInt().toByte()
  for(i in 0..1)report[4+i]=(value(buttons,6+i).coerceIn(0.0,1.0)*255).roundToInt().toByte()
  val x=(if(down(15))1 else 0)-(if(down(14))1 else 0)
  val y=(if(down(13))1 else 0)-(if(down(12))1 else 0)
  report[6]=when(x to y){0 to -1->0;1 to -1->1;1 to 0->2;1 to 1->3;0 to 1->4;-1 to 1->5;-1 to 0->6;-1 to -1->7;else->8}.toByte()
  var bits=0
  for((bit,input)in intArrayOf(0,1,2,3,4,5,8,9,-1,10,11).withIndex())if(input>=0&&down(input))bits=bits or (1 shl bit)
  report[7]=bits.toByte();report[8]=(bits ushr 8).toByte()
  return report // BluetoothHidDevice takes the report ID separately, never prepend it here.
 }
 fun neutral()=encode(DoubleArray(4),DoubleArray(16))
}

@TargetApi(28)
@SuppressLint("MissingPermission") // Activity requests CONNECT/ADVERTISE; guard revocation at every IPC.
class BluetoothGamepad(owner:Context) {
 private val context=owner.applicationContext
 private val adapter=(context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
 private val handler=Handler(Looper.getMainLooper())
 private var hid:BluetoothHidDevice?=null
 private var binding=false;private var generation=0;private var closed=false
 private var wanted=false;private var foreground=true;private var registering=false;private var disconnecting=false
 private var pending:BluetoothDevice?=null
 private var latest=BluetoothGamepadReport.neutral();private var sent:ByteArray?=null;private var lastAttempt=-500L
 var supported=false;private set
 var registered=false;private set
 var connected:BluetoothDevice?=null;private set
 var message=tr("Checking Bluetooth controller support…");private set
 var onChanged:()->Unit={}
 val hasAdapter get()=adapter!=null
 val enabled get()=try{adapter?.isEnabled==true}catch(_:SecurityException){false}
 val connecting get()=pending!=null&&!disconnecting
 val busy get()=pending!=null||disconnecting
 private fun changed(text:String){val different=message!=text;message=text;if(!closed&&different)onChanged()}
 private fun <T> bluetooth(fallback:T,action:()->T):T=try{action()}catch(_:SecurityException){changed(tr("Allow Nearby devices access to use Bluetooth controller."));fallback}catch(_:IllegalStateException){changed(tr("Bluetooth is unavailable; turn it on and try again."));fallback}
 fun name(device:BluetoothDevice)=try{device.name?.takeIf{it.isNotBlank()}?:device.address}catch(_:SecurityException){tr("Paired device")}
 /* The computer picked in Android's own device list (Companion Device Manager, as Google Play's Families
  * rules ask): paired here if it is not yet, then connected. The app never lists the phone's other devices. */
 private var chosen:BluetoothDevice?=null
 private var connectWhenReady:BluetoothDevice?=null
 fun choose(device:BluetoothDevice){
  if(closed)return
  val state=bluetooth(BluetoothDevice.BOND_NONE){device.bondState}
  if(state==BluetoothDevice.BOND_BONDED){chosen=null;connectOrWait(device);return}
  chosen=device
  if(state==BluetoothDevice.BOND_BONDING){changed(tr("Pairing with {0}…",name(device)));return}
  if(bluetooth(false){device.createBond()})changed(tr("Pairing with {0}: accept the code on both screens.",name(device)))
  else {chosen=null;changed(tr("Could not pair. Open Bluetooth settings on your computer and try again."))}
 }
 private fun connectOrWait(device:BluetoothDevice){if(registered)connect(device) else {connectWhenReady=device;changed(tr("Starting Bluetooth controller…"))}}

 private val receiver=object:BroadcastReceiver(){override fun onReceive(context:Context,intent:Intent){
  when(intent.action){
   BluetoothAdapter.ACTION_STATE_CHANGED->{if(enabled)probe()else {releaseProxy();changed(tr("Turn on Bluetooth to use Bluetooth controller."))}}
   BluetoothDevice.ACTION_BOND_STATE_CHANGED->{
    @Suppress("DEPRECATION") val device=if(Build.VERSION.SDK_INT>=33)intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice::class.java) else intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    val target=chosen
    if(!closed&&target!=null&&device==target)when(intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE,BluetoothDevice.ERROR)){
     BluetoothDevice.BOND_BONDED->{chosen=null;connectOrWait(target)}
     BluetoothDevice.BOND_NONE->{chosen=null;changed(tr("Pairing did not finish; try again."))}
    }
    if(!closed)onChanged()
   }
  }
 }}
 init {
  val filter=IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply{addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)}
  if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED)else context.registerReceiver(receiver,filter)
 }
 fun probe(){
  if(closed)return
  if(adapter==null){changed(tr("This phone does not support Bluetooth controller mode."));return}
  if(!enabled){changed(tr("Turn on Bluetooth to use Bluetooth controller."));return}
  if(hid!=null){if(wanted)register();return};if(binding)return
  binding=true;val token=++generation;changed(tr("Checking Bluetooth controller support…"))
  val listener=object:BluetoothProfile.ServiceListener {
   override fun onServiceConnected(profile:Int,proxy:BluetoothProfile){
    if(closed||token!=generation){adapter.closeProfileProxy(profile,proxy);return}
    handler.removeCallbacks(profileTimeout);binding=false
    hid=proxy as? BluetoothHidDevice;supported=hid!=null
    if(!supported){adapter.closeProfileProxy(profile,proxy);changed(tr("This phone does not support Bluetooth controller mode."));return}
    changed(tr("Bluetooth controller is ready."));if(wanted)register()
   }
   override fun onServiceDisconnected(profile:Int){if(!closed&&token==generation){releaseProxy();changed(tr("Bluetooth is unavailable; turn it on and try again."))}}
  }
  if(bluetooth(false){adapter.getProfileProxy(context,listener,BluetoothProfile.HID_DEVICE)})handler.postDelayed(profileTimeout,5000)
  else {binding=false;generation++;changed(tr("This phone does not support Bluetooth controller mode."))}
 }
 private val profileTimeout=Runnable{if(binding){binding=false;generation++;supported=false;changed(tr("This phone does not support Bluetooth controller mode."))}}
 fun start(){wanted=true;probe()}
 private fun register(){
  val proxy=hid?:return;if(closed||!wanted||!foreground||registered||registering)return
  registering=true;changed(tr("Starting Bluetooth controller…"))
  val sdp=BluetoothHidDeviceAppSdpSettings("Controller+","Controller+ gamepad","Controller+",(BluetoothHidDevice.SUBCLASS1_NONE.toInt() or BluetoothHidDevice.SUBCLASS2_GAMEPAD.toInt()).toByte(),BluetoothGamepadReport.descriptor)
  if(!bluetooth(false){proxy.registerApp(sdp,null,null,{handler.post(it)},callback(generation))}){registering=false;changed(tr("Bluetooth controller could not start; close other controller apps and try again."))}
 }
 private fun callback(token:Int)=object:BluetoothHidDevice.Callback(){
  override fun onAppStatusChanged(pluggedDevice:BluetoothDevice?,registered:Boolean){
   if(closed||token!=generation)return
   val wasRegistering=registering;registering=false;this@BluetoothGamepad.registered=registered
   if(!registered){clearConnection();changed(if(foreground)tr("Bluetooth controller could not start; close other controller apps and try again.")else tr("Bluetooth controller is paused; return here to reconnect."));if(!wasRegistering&&wanted&&foreground)register()}
   else if(!wanted){bluetooth(false){hid?.unregisterApp()==true}}
   else {
    changed(tr("Bluetooth controller is ready."))
    val already=bluetooth(emptyList<BluetoothDevice>()){hid?.connectedDevices?:emptyList()}.firstOrNull()
    if(already!=null)onConnectionStateChanged(already,BluetoothProfile.STATE_CONNECTED)
    else connectWhenReady?.let{connectWhenReady=null;connect(it)}
   }
  }
  override fun onConnectionStateChanged(device:BluetoothDevice,state:Int){
   if(closed||token!=generation)return
   when(state){
    BluetoothProfile.STATE_CONNECTED->{
     if(!wanted||disconnecting||(connected!=null&&connected!=device)){bluetooth(false){hid?.disconnect(device)==true};return}
     handler.removeCallbacks(connectTimeout);pending=null;connected=device;latest=BluetoothGamepadReport.neutral();sent=null;schedule();changed(tr("Connected to {0}.",name(device)))
    }
    BluetoothProfile.STATE_CONNECTING->{if(!wanted||disconnecting||(connected!=null&&connected!=device)){bluetooth(false){hid?.disconnect(device)==true};return};if(pending==null&&connected==null){pending=device;handler.postDelayed(connectTimeout,15000)};changed(tr("Connecting to {0}…",name(device)))}
    BluetoothProfile.STATE_DISCONNECTING->{if(connected==device){neutral();disconnecting=true;changed(tr("Disconnecting…"))}}
    BluetoothProfile.STATE_DISCONNECTED->{if(device==connected||device==pending){clearConnection();changed(tr("Not connected."))}}
   }
  }
  override fun onGetReport(device:BluetoothDevice,type:Byte,id:Byte,bufferSize:Int){
   if(closed||token!=generation)return
   when {
    type!=BluetoothHidDevice.REPORT_TYPE_INPUT||id.toInt()!=BluetoothGamepadReport.ID->error(device,BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
    bufferSize!=0&&bufferSize<BluetoothGamepadReport.SIZE->error(device,BluetoothHidDevice.ERROR_RSP_INVALID_PARAM)
    else->bluetooth(false){hid?.replyReport(device,type,id,latest.copyOf())==true}
   }
  }
  override fun onSetReport(device:BluetoothDevice,type:Byte,id:Byte,data:ByteArray){if(!closed&&token==generation)error(device,BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)}
  override fun onInterruptData(device:BluetoothDevice,reportId:Byte,data:ByteArray){/* No output reports declared; ignore unsolicited rumble data. */}
  override fun onSetProtocol(device:BluetoothDevice,protocol:Byte){if(!closed&&token==generation&&protocol!=BluetoothHidDevice.PROTOCOL_REPORT_MODE)error(device,BluetoothHidDevice.ERROR_RSP_UNSUPPORTED_REQ)}
  override fun onVirtualCableUnplug(device:BluetoothDevice){if(!closed&&token==generation&&(device==connected||device==pending)){clearConnection();changed(tr("Not connected."))}}
 }
 private fun error(device:BluetoothDevice,error:Byte){bluetooth(false){hid?.reportError(device,error)==true}}
 private val connectTimeout=Runnable{val device=pending;if(device!=null){bluetooth(false){hid?.disconnect(device)==true};clearConnection();changed(tr("Could not connect; try again or check your other device’s Bluetooth settings."))}}
 fun connect(device:BluetoothDevice){
  if(closed||!registered||connected!=null||busy)return
  pending=device;changed(tr("Connecting to {0}…",name(device)))
  if(bluetooth(false){hid?.connect(device)==true})handler.postDelayed(connectTimeout,15000)
  else {pending=null;changed(tr("Could not connect; try again or check your other device’s Bluetooth settings."))}
 }
 fun input(axes:DoubleArray,buttons:DoubleArray){if(!closed&&wanted&&foreground&&!disconnecting&&connected!=null){latest=BluetoothGamepadReport.encode(axes,buttons);schedule()}}
 private val pump=Runnable{
  val device=connected
  if(!closed&&registered&&device!=null){
   val now=SystemClock.uptimeMillis()
   if(!latest.contentEquals(sent)||now-lastAttempt>=500){lastAttempt=now;if(bluetooth(false){hid?.sendReport(device,BluetoothGamepadReport.ID,latest)==true})sent=latest.copyOf()}
   // Failed sends retry at 500 ms, not in a tight IPC loop.
   handler.postDelayed(heartbeat,500)
  }
 }
 private val heartbeat=Runnable{schedule()}
 private fun schedule(){
  if(closed||!registered||connected==null)return
  handler.removeCallbacks(pump);handler.removeCallbacks(heartbeat)
  val now=SystemClock.uptimeMillis()
  val due=lastAttempt+if(latest.contentEquals(sent))500 else 8
  handler.postDelayed(pump,(due-now).coerceAtLeast(0))
 }
 fun neutral(){latest=BluetoothGamepadReport.neutral();schedule()}
 fun pause(){foreground=false;neutral()}
 fun resume(){foreground=true;if(wanted){probe();schedule()}}
 fun disconnect(){
  if(closed||disconnecting)return
  val device=connected?:pending?:return
  disconnecting=true;neutral();handler.removeCallbacks(connectTimeout);changed(tr("Disconnecting…"))
  // Give the rate-limited neutral report its slot before requesting disconnection.
  handler.postDelayed({if(!closed&&!bluetooth(false){hid?.disconnect(device)==true}){disconnecting=false;changed(tr("Could not disconnect; try again."))}},8)
 }
 private fun clearConnection(){handler.removeCallbacks(pump);handler.removeCallbacks(heartbeat);handler.removeCallbacks(connectTimeout);connected=null;pending=null;connectWhenReady=null;disconnecting=false;latest=BluetoothGamepadReport.neutral();sent=null}
 private fun releaseProxy(){generation++;binding=false;supported=false;registering=false;registered=false;clearConnection();handler.removeCallbacks(profileTimeout);hid?.let{adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE,it)};hid=null}
 fun close(){
  if(closed)return
  wanted=false;closed=true;context.unregisterReceiver(receiver);handler.removeCallbacksAndMessages(null)
  val proxy=hid;val device=connected?:pending;val wasRegistered=registered||registering
  // Teardown also observes the 8 ms spacing; retain the proxy until neutral is queued.
  handler.postDelayed({
   if(proxy!=null){connected?.let{bluetooth(false){proxy.sendReport(it,BluetoothGamepadReport.ID,BluetoothGamepadReport.neutral())}};if(device!=null)bluetooth(false){proxy.disconnect(device)};if(wasRegistered)bluetooth(false){proxy.unregisterApp()}}
   releaseProxy()
  },(lastAttempt+8-SystemClock.uptimeMillis()).coerceAtLeast(0))
 }
}
