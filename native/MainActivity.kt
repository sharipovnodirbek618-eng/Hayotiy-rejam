package uz.rejam.app

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.WindowManager
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

class MainActivity : FlutterActivity() {
    private val prefs by lazy { getSharedPreferences("rejam_secure", Context.MODE_PRIVATE) }
    private var authenticated = false
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        ReminderReceiver.createChannel(this)
    }
    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger,"uz.rejam.app/native").setMethodCallHandler { call, result ->
            try {
                when(call.method) {
                    "lock" -> { authenticated=false; result.success(null) }
                    "hasPin" -> result.success(prefs.contains("verifier"))
                    "setPin" -> { check(!prefs.contains("verifier")); writePin(call.arguments as String); authenticated=true; result.success(null) }
                    "verifyPin" -> { val v=verify(call.arguments as String); authenticated=v=="ok"; result.success(v) }
                    "changePin" -> { check(authenticated); val v=verify(call.argument<String>("old")!!); if(v=="ok") writePin(call.argument<String>("new")!!); result.success(v) }
                    "load" -> { check(authenticated); result.success(prefs.getString("data",null)?.let { decrypt(it) }) }
                    "save" -> { check(authenticated); check(prefs.edit().putString("data",encrypt(call.arguments as String)).commit()); result.success(null) }
                    "cancelReminder" -> { check(authenticated); alarm().cancel(pending(call.arguments as String)); result.success(null) }
                    "scheduleReminder" -> { check(authenticated); val id=call.argument<String>("id")!!; val at=call.argument<Number>("at")!!.toLong(); alarm().setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pending(id)); if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS),101); result.success(null) }
                    "notificationSettings" -> { val intent=Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName); startActivity(intent); result.success(null) }
                    else -> result.notImplemented()
                }
            } catch(e: Exception) { result.error("REJAM_ERROR",e.message,null) }
        }
    }
    private fun alarm()=getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private fun pending(id:String):PendingIntent { val intent=Intent(this,ReminderReceiver::class.java).apply { data=Uri.parse("rejam://reminder/$id") }; return PendingIntent.getBroadcast(this,0,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE) }
    private fun b64(v:ByteArray)=Base64.encodeToString(v,Base64.NO_WRAP)
    private fun un64(v:String)=Base64.decode(v,Base64.NO_WRAP)
    private fun hash(pin:String,salt:ByteArray):ByteArray { val spec=PBEKeySpec(pin.toCharArray(),salt,180000,256); return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() } }
    private fun writePin(pin:String) { require(pin.matches(Regex("[0-9]{4}"))); val salt=ByteArray(16).also { SecureRandom().nextBytes(it) }; check(prefs.edit().putString("salt",b64(salt)).putString("verifier",b64(hash(pin,salt))).putInt("fail",0).putLong("lockUntil",0).commit()) }
    private fun verify(pin:String):String { val now=System.currentTimeMillis(); if(prefs.getLong("lockUntil",0)>now)return "locked"; val salt=prefs.getString("salt",null)?:return "wrong"; val verifier=prefs.getString("verifier",null)?:return "wrong"; if(MessageDigest.isEqual(hash(pin,un64(salt)),un64(verifier))) { prefs.edit().putInt("fail",0).putLong("lockUntil",0).commit(); return "ok" }; val n=prefs.getInt("fail",0)+1; if(n>=5){prefs.edit().putInt("fail",0).putLong("lockUntil",now+30000).commit();return "locked"};prefs.edit().putInt("fail",n).commit();return "wrong" }
    private fun key():SecretKey { val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }; val existing=ks.getKey("rejam_data_v1",null); if(existing is SecretKey)return existing; return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply { init(KeyGenParameterSpec.Builder("rejam_data_v1",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()) }.generateKey() }
    private fun encrypt(raw:String):String { val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key());return b64(c.iv)+":"+b64(c.doFinal(raw.toByteArray(Charsets.UTF_8))) }
    private fun decrypt(raw:String):String { val parts=raw.split(":",limit=2);val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,un64(parts[0])));return String(c.doFinal(un64(parts[1])),Charsets.UTF_8) }
}
class ReminderReceiver:BroadcastReceiver(){
    companion object { const val CHANNEL="rejam_reminders";fun createChannel(context:Context){val manager=context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager;manager.createNotificationChannel(NotificationChannel(CHANNEL,"Hayotiy rejam eslatmalari",NotificationManager.IMPORTANCE_DEFAULT))} }
    override fun onReceive(context:Context,intent:Intent){ if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;createChannel(context);val open=PendingIntent.getActivity(context,0,Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE);val notification=Notification.Builder(context,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Hayotiy rejam — eslatma").setContentText("Vazifangiz muddati yaqinlashmoqda. Ilovani oching.").setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build();(context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(intent.data.toString().hashCode(),notification) }
}
