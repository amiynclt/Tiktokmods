package io.hushlsp;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;

/** Read-only port tracker: deliberately no fake switches for hooks that do not exist yet. */
public class HushFeedCatalogActivity extends Activity {
 private static final int BG=Color.rgb(10,13,22), PANEL=Color.rgb(21,27,42), MUTED=Color.rgb(155,166,190), ACCENT=Color.rgb(105,225,205);
 private LinearLayout list;
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);build();}
 private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
 private GradientDrawable bg(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));d.setStroke(dp(1),Color.rgb(42,53,73));return d;}
 private TextView txt(String s,int z,int c,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
 
 private android.content.SharedPreferences prefs(){return getSharedPreferences("io.hushlsp_preferences",MODE_PRIVATE);}
 private void exposePrefsToLsposed(){try{java.io.File f=new java.io.File(getApplicationInfo().dataDir+"/shared_prefs/io.hushlsp_preferences.xml");f.setReadable(true,false);}catch(Throwable ignored){}}
 private void addHookDiagnostics(LinearLayout page){
  TextView heading=txt("LIVE TIKTOK HOOK DIAGNOSTICS",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  TextView explain=txt("These reports come from TikTok's process. LOADED means LSPosed entered the module; ARMED means a discovery hook is watching; MATCHED means a target method was found and hooked; INVOKED means that method actually ran. REGISTERED only confirms Android framework hook registration—not that TikTok used it.",11,MUTED,false);
  card.addView(explain);
  LinearLayout rows=new LinearLayout(this);rows.setOrientation(1);card.addView(rows);
  String[][] items={{"module","LSPosed entry point"},{"settings_entry","In-TikTok settings shortcut"},{"app_attach","TikTok application startup"},{"core","Core runtime hook setup"},{"privacy_discovery","Privacy reporter discovery"},{"story_discovery","Story saver discovery"},{"photo_discovery","Photo-save discovery"},{"photo_save","Photo-save method"},{"profile_avatar_discovery","Profile-avatar discovery"},{"profile_avatar","Profile-picture save"},{"ghost_story","Ghost story-view reporter"},{"ghost_profile","Ghost profile-view reporter"},{"ghost_typing","Ghost typing reporter"},{"story_save","Story saver component"},{"screen_capture","Screen-capture callbacks"},{"turn_off_haptics","Turn off haptics"},{"hide_read_receipts","Hide read receipts"},{"hide_read_receipts_discovery","Read receipt sender discovery"},{"duet_stitch","Duet / Stitch permission methods"},{"feed_hide_ads","Feed: hide ads and promotions"},{"feed_hide_live","Feed: hide LIVE"},{"feed_hide_stories","Feed: hide stories"},{"feed_hide_photos","Feed: hide photo posts"},{"feed_hide_shop","Feed: hide Shop posts"},{"feed_block_keywords","Feed: blocked caption keywords"},{"feed_block_sounds","Feed: blocked sounds"}};
  Runnable refresh=()->{
   rows.removeAllViews();
   android.content.SharedPreferences status=getSharedPreferences(HushHookStatus.PREFS,MODE_PRIVATE);
   for(String[] item:items){
    String state=status.getString(item[0]+".state","NOT REPORTED");
    String detail=status.getString(item[0]+".detail","");
    long time=status.getLong(item[0]+".time",0L);
    TextView line=txt(item[1]+"  •  "+state,13,
      ("MATCHED".equals(state)||"INVOKED".equals(state)||"LOADED".equals(state)||"REGISTERED".equals(state)||"ARMED".equals(state))?ACCENT:Color.WHITE,true);
    line.setPadding(0,dp(9),0,dp(2));rows.addView(line);
    if(!detail.isEmpty()){TextView d=txt(detail,10,MUTED,false);rows.addView(d);}
    if(time>0){TextView t=txt(android.text.format.DateFormat.format("MMM d, HH:mm:ss",time).toString(),9,MUTED,false);rows.addView(t);}
    View sep=new View(this);sep.setBackgroundColor(Color.rgb(42,53,73));LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(1));sp.topMargin=dp(6);rows.addView(sep,sp);
   }
  };
  Button refreshButton=new Button(this);refreshButton.setText("Refresh hook status");refreshButton.setOnClickListener(v->refresh.run());card.addView(refreshButton);
  refresh.run();
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private void addRuntimeSwitches(LinearLayout page){
  TextView heading=txt("ACTIVE RUNTIME PORTS — INTERFACE",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  addSwitch(page,"Turn off screen transitions","Removes TikTok's screen-to-screen animations. In-feed swipes are not changed.","hush_interface_no_transitions");
  addSwitch(page,"Turn off haptics","Stops TikTok-triggered View haptics and unpatterned vibration calls. Notification vibration patterns and keyboard/system haptics are left alone. Long-press framework feedback is not covered by this runtime-only port.","hush_interaction_turn_off_haptics");
  addSwitch(page,"Hide launcher shortcuts","Removes TikTok's dynamic long-press launcher shortcuts. Pinned shortcuts are not touched.","hush_interface_hide_shortcuts");
  TextView privacy=txt("ACTIVE RUNTIME PORTS — PRIVACY",12,ACCENT,true);privacy.setPadding(0,dp(18),0,dp(8));page.addView(privacy);
  addSwitch(page,"Block contact list access","Returns an empty contacts cursor to TikTok; other content providers continue normally.","hush_privacy_block_contacts");
  addSwitch(page,"Block installed app scanning","Hides installed-app inventory and launcher enumeration. App launches and share intents are left alone.","hush_privacy_block_installed_apps");
  addSwitch(page,"Location access governor","Blocks LocationManager reads and update registrations inside TikTok. Network-side location APIs are not covered by this runtime hook.","hush_privacy_block_location");
  addSwitch(page,"Block clipboard reads","Returns no clipboard content and reports no primary clip to TikTok.","hush_privacy_block_clipboard");
  addSwitch(page,"Block advertising ID","Returns the standard all-zero advertising ID and reports ad tracking as limited. This covers Google AdvertisingIdClient.Info when present; other SDK-specific paths may remain.","hush_privacy_block_ad_id");
  addSwitch(page,"Ghost mode: hide story views","Suppresses TikTok story-view and story-interaction report methods when their named runtime API is present. Previously recorded views cannot be undone.","hush_privacy_ghost_story_views");
  addSwitch(page,"Ghost mode: hide profile visits","Suppresses the profile-view report method when TikTok loads its named ProfileViewerApiService. Previously recorded visits cannot be undone.","hush_privacy_ghost_profile_views");
  addSwitch(page,"Ghost mode: hide typing status","Suppresses the one-string typing-status sender when TikTok loads its named TypingStatusSenderTimer.","hush_privacy_ghost_typing");
  TextView inbox=txt("ACTIVE RUNTIME PORTS — INBOX",12,ACCENT,true);inbox.setPadding(0,dp(18),0,dp(8));page.addView(inbox);
  addSwitch(page,"Hide read receipts","Suppresses only TikTok IM requests whose request body contains mark_conversation_read_body or batch_mark_read_body. Your local unread badge still clears. If TikTok changes the request shape, the request is sent normally.","hush_privacy_hide_read_receipts");
  TextView feed=txt("ACTIVE RUNTIME PORTS — FEED",12,ACCENT,true);feed.setPadding(0,dp(18),0,dp(8));page.addView(feed);
  addSwitch(page,"Hide clearly marked ads","Filters FeedItemList entries using TikTok's explicit ad flags, raw-ad metadata, promotional-music flag, pseudo-ad metadata and known Lemon8 insert-card markers. Disclosure-only and separate preload/search ad routes are not covered yet.","hush_feed_hide_ads");
  addSwitch(page,"Hide LIVE videos","Filters feed items identified by TikTok's live ID, live replay flag, live type or LIVE aweme type. It does not hide standalone LIVE room surfaces.","hush_feed_hide_live");
  addSwitch(page,"Hide story posts","Filters TikTok story items from FeedItemList responses. Story tray and profile-ring UI are separate surfaces.","hush_feed_hide_stories");
  addSwitch(page,"Hide photo posts","Filters photo-mode posts identified by imageInfos or photo-mode image/text metadata.","hush_feed_hide_photos");
  addSwitch(page,"Hide TikTok Shop posts","Filters known Shop placeholder posts and LIVE items carrying the isLiveHasProduct flag. Other commerce cards still need dedicated hooks.","hush_feed_hide_shop");
  addFeedKeywordControls(page);
  addFeedSoundControls(page);
  TextView downloads=txt("ACTIVE RUNTIME PORTS — DOWNLOADS",12,ACCENT,true);downloads.setPadding(0,dp(18),0,dp(8));page.addView(downloads);
  addSwitch(page,"Allow screenshots and Circle to Search","Prevents TikTok windows from applying Android FLAG_SECURE, allowing screenshots and screen capture. Restart TikTok after changing this setting.","hush_download_allow_screen_capture");
  addFolderControls(page);
  addSwitch(page,"Prefer watermark-free download URL","Redirects TikTok video saves to its own clean-download address when TikTok 48.0.4 exposes it. This does not guarantee creator-restricted downloads or remove a watermark already embedded in the media.","hush_download_no_watermark");
  addSwitch(page,"Save original photo posts","Intercepts TikTok's photo-save job when its runtime signature is detected and downloads the selected still images, preferring TikTok's no-watermark image URLs. Live-photo/video selections remain native.","hush_download_original_photos");
  addSwitch(page,"Save stories by long-press","Adds a long-press save action to the story play-area view. Video stories are downloaded as MP4; photo-mode stories are routed through the original-photo worker. Story picker and share-sheet integration are not included yet.","hush_download_save_story");
  addSwitch(page,"Save profile pictures by long-press","Uses HushFeed avatar-gesture fingerprints to resolve the current profile and save its largest available avatar to Pictures/TikTok. Device testing is still required.","hush_download_save_profile_picture");
  addSwitch(page,"Allow Duet and Stitch","Relaxes creator friends-only restrictions on Duet and Stitch. Commercial restrictions, private posts and other independent TikTok restrictions remain in force.","hush_download_allow_duet_stitch");
  addSwitch(page,"Allow Add to Story","Relaxes the creator's content-reuse permission for Add to Story. TikTok may still reject private, expired or otherwise ineligible posts.","hush_download_allow_add_to_story");
  addDownloadOptions(page);
 }


 private void addFeedKeywordControls(LinearLayout page){
  TextView heading=txt("CUSTOM FEED FILTERING",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  Switch enabledSwitch=new Switch(this);enabledSwitch.setText("Block caption keywords");enabledSwitch.setTextColor(Color.WHITE);enabledSwitch.setChecked(prefs().getBoolean("hush_feed_block_keywords",false));card.addView(enabledSwitch);
  TextView description=txt("One phrase per line or separated by commas. Matching is case-insensitive and checks the post caption. HushFeed's advanced quoted AND/NOT syntax and sticker-text matching are not included in this first runtime port.",11,MUTED,false);description.setPadding(0,dp(5),0,dp(8));card.addView(description);
  EditText words=new EditText(this);words.setTextColor(Color.WHITE);words.setHintTextColor(MUTED);words.setGravity(Gravity.TOP|Gravity.START);words.setMinLines(3);words.setMaxLines(7);words.setHint("e.g. spoiler\\ncrypto scam\\n#giveaway");words.setText(prefs().getString("hush_feed_blocked_caption_words",""));card.addView(words);
  Button save=new Button(this);save.setText("Save blocked keywords");save.setOnClickListener(v->{String value=words.getText().toString();prefs().edit().putString("hush_feed_blocked_caption_words",value).putBoolean("hush_feed_block_keywords",enabledSwitch.isChecked()).commit();exposePrefsToLsposed();Toast.makeText(this,"Feed keyword rules saved.",Toast.LENGTH_SHORT).show();});card.addView(save);
  enabledSwitch.setOnCheckedChangeListener((button,checked)->{prefs().edit().putBoolean("hush_feed_block_keywords",checked).commit();exposePrefsToLsposed();});
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private void addFeedSoundControls(LinearLayout page){
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  Switch enabledSwitch=new Switch(this);enabledSwitch.setText("Block sounds");enabledSwitch.setTextColor(Color.WHITE);enabledSwitch.setChecked(prefs().getBoolean("hush_feed_block_sounds",false));card.addView(enabledSwitch);
  TextView description=txt("Enter exact sound IDs and/or words in sound titles. Separate entries with commas or new lines. Title matching is case-insensitive and uses substring matching.",11,MUTED,false);description.setPadding(0,dp(5),0,dp(8));card.addView(description);
  EditText ids=new EditText(this);ids.setSingleLine(false);ids.setTextColor(Color.WHITE);ids.setHintTextColor(MUTED);ids.setHint("Blocked sound IDs");ids.setText(prefs().getString("hush_feed_blocked_sound_ids",""));card.addView(ids);
  EditText names=new EditText(this);names.setSingleLine(false);names.setTextColor(Color.WHITE);names.setHintTextColor(MUTED);names.setHint("Blocked sound names / phrases");names.setText(prefs().getString("hush_feed_blocked_sound_names",""));card.addView(names);
  Button save=new Button(this);save.setText("Save blocked sounds");save.setOnClickListener(v->{prefs().edit().putString("hush_feed_blocked_sound_ids",ids.getText().toString()).putString("hush_feed_blocked_sound_names",names.getText().toString()).putBoolean("hush_feed_block_sounds",enabledSwitch.isChecked()).commit();exposePrefsToLsposed();Toast.makeText(this,"Blocked sounds saved.",Toast.LENGTH_SHORT).show();});card.addView(save);
  enabledSwitch.setOnCheckedChangeListener((button,checked)->{prefs().edit().putBoolean("hush_feed_block_sounds",checked).commit();exposePrefsToLsposed();});
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private void addDownloadOptions(LinearLayout page){
  TextView heading=txt("VIDEO DOWNLOAD OPTIONS",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  TextView q=txt("Preferred video quality",13,Color.WHITE,true);card.addView(q);
  String[] qualities={"Automatic","Highest available","1080p","720p","540p","480p","360p","Lowest available"};
  String[] qualityValues={"auto","highest","1080","720","540","480","360","lowest"};
  Spinner quality=new Spinner(this);quality.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,qualities));
  String current=prefs().getString("hush_download_video_quality","auto");quality.setSelection(indexOf(qualityValues,current));card.addView(quality);
  TextView c=txt("Preferred codec",13,Color.WHITE,true);c.setPadding(0,dp(10),0,0);card.addView(c);
  String[] codecs={"Automatic (TikTok default)","H.264 only","HEVC first"};String[] codecValues={"auto","h264","hevc"};
  Spinner codec=new Spinner(this);codec.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,codecs));
  codec.setSelection(indexOf(codecValues,prefs().getString("hush_download_video_codec","auto")));card.addView(codec);
  TextView prefixLabel=txt("Video filename prefix",13,Color.WHITE,true);prefixLabel.setPadding(0,dp(10),0,0);card.addView(prefixLabel);
  EditText videoPrefix=new EditText(this);videoPrefix.setSingleLine(true);videoPrefix.setTextColor(Color.WHITE);videoPrefix.setHintTextColor(MUTED);videoPrefix.setHint("Optional, e.g. TikTok_");videoPrefix.setText(prefs().getString("hush_download_video_prefix",""));card.addView(videoPrefix);
  TextView photoLabel=txt("Photo filename prefix",13,Color.WHITE,true);photoLabel.setPadding(0,dp(10),0,0);card.addView(photoLabel);
  EditText photoPrefix=new EditText(this);photoPrefix.setSingleLine(true);photoPrefix.setTextColor(Color.WHITE);photoPrefix.setHintTextColor(MUTED);photoPrefix.setHint("Optional prefix");photoPrefix.setText(prefs().getString("hush_download_photo_prefix",""));card.addView(photoPrefix);
  TextView photoTemplateLabel=txt("Photo filename template",13,Color.WHITE,true);photoTemplateLabel.setPadding(0,dp(10),0,0);card.addView(photoTemplateLabel);
  EditText photoTemplate=new EditText(this);photoTemplate.setSingleLine(true);photoTemplate.setTextColor(Color.WHITE);photoTemplate.setHintTextColor(MUTED);photoTemplate.setHint("{creator}_{video_id}_{index}");photoTemplate.setText(prefs().getString("hush_download_photo_filename_template","{creator}_{video_id}_{index}"));card.addView(photoTemplate);
  TextView templateHelp=txt("Tokens: {creator}, {date} (post date; enabled by the date switch), {video_id}, {index}. Unsupported filename characters are replaced safely. This applies to HushLSP's intercepted still-photo saver.",11,MUTED,false);templateHelp.setPadding(0,dp(5),0,0);card.addView(templateHelp);
  Switch videoDate=new Switch(this);videoDate.setText("Add date to video filenames");videoDate.setTextColor(Color.WHITE);videoDate.setChecked(prefs().getBoolean("hush_download_video_date",false));card.addView(videoDate);
  Switch photoDate=new Switch(this);photoDate.setText("Add date to photo filenames");photoDate.setTextColor(Color.WHITE);photoDate.setChecked(prefs().getBoolean("hush_download_photo_date",false));card.addView(photoDate);
  TextView concurrencyLabel=txt("Maximum simultaneous photo saves",13,Color.WHITE,true);concurrencyLabel.setPadding(0,dp(10),0,0);card.addView(concurrencyLabel);
  String[] concurrencyNames={"1 at a time","2 at a time","3 at a time","4 at a time","5 at a time"};int[] concurrencyValues={1,2,3,4,5};
  Spinner concurrency=new Spinner(this);concurrency.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,concurrencyNames));
  concurrency.setSelection(Math.max(0,Math.min(4,prefs().getInt("hush_download_saves_at_once",3)-1)));card.addView(concurrency);
  Switch unmetered=new Switch(this);unmetered.setText("Download photos on unmetered networks only");unmetered.setTextColor(Color.WHITE);unmetered.setChecked(prefs().getBoolean("hush_download_unmetered_only",false));card.addView(unmetered);
  Switch detailsText=new Switch(this);detailsText.setText("Save photo post details as text");detailsText.setTextColor(Color.WHITE);detailsText.setChecked(prefs().getBoolean("hush_download_details",false));card.addView(detailsText);
  Switch detailsJson=new Switch(this);detailsJson.setText("Save photo post details as JSON");detailsJson.setTextColor(Color.WHITE);detailsJson.setChecked(prefs().getBoolean("hush_download_details_json",false));card.addView(detailsJson);
  Switch tags=new Switch(this);tags.setText("Include hashtags in details JSON");tags.setTextColor(Color.WHITE);tags.setChecked(prefs().getBoolean("hush_download_tags",false));card.addView(tags);
  TextView detailsHelp=txt("Writes a .txt and/or .json sidecar beside intercepted still-photo saves with the post ID, creator, caption, creation time, image count and available engagement/sound metadata. Hashtags can be included in JSON. Android 10+ only.",11,MUTED,false);detailsHelp.setPadding(0,dp(5),0,0);card.addView(detailsHelp);
  TextView note=txt("Quality selection uses TikTok's listed playable renditions. Codec preference applies when a specific quality is selected; Automatic leaves rendition choice to TikTok. DASH videos stay on TikTok's native route to preserve separate audio. HEVC may not play on every device.",11,MUTED,false);note.setPadding(0,dp(8),0,0);card.addView(note);
  Button save=new Button(this);save.setText("Save download options");save.setOnClickListener(v->{
   String vp=videoPrefix.getText().toString().trim(),pp=photoPrefix.getText().toString().trim();
   if(vp.length()>32||pp.length()>32){Toast.makeText(this,"Filename prefixes must be 32 characters or fewer.",Toast.LENGTH_LONG).show();return;}
   prefs().edit().putString("hush_download_video_quality",qualityValues[quality.getSelectedItemPosition()])
    .putString("hush_download_video_codec",codecValues[codec.getSelectedItemPosition()])
    .putString("hush_download_video_prefix",vp).putString("hush_download_photo_prefix",pp)
    .putString("hush_download_photo_filename_template",photoTemplate.getText().toString().trim())
    .putBoolean("hush_download_video_date",videoDate.isChecked()).putBoolean("hush_download_photo_date",photoDate.isChecked())
    .putInt("hush_download_saves_at_once",concurrencyValues[concurrency.getSelectedItemPosition()]).putBoolean("hush_download_unmetered_only",unmetered.isChecked())
    .putBoolean("hush_download_details",detailsText.isChecked())
    .putBoolean("hush_download_details_json",detailsJson.isChecked())
    .putBoolean("hush_download_tags",tags.isChecked()).commit();
   exposePrefsToLsposed();Toast.makeText(this,"Download options saved. Restart TikTok.",Toast.LENGTH_SHORT).show();
  });card.addView(save);
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private int indexOf(String[] values,String value){for(int i=0;i<values.length;i++)if(values[i].equals(value))return i;return 0;}

 private void addFolderControls(LinearLayout page){
  TextView heading=txt("DOWNLOAD FOLDERS (ANDROID 10+)",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  TextView info=txt("Choose folders under DCIM. TikTok saves routed through MediaStore use these paths; app-specific or legacy file-writing paths may not be affected.",12,MUTED,false);card.addView(info);
  EditText video=new EditText(this);video.setSingleLine(true);video.setTextColor(Color.WHITE);video.setHintTextColor(MUTED);video.setHint("Video folder (default DCIM/TikTok)");video.setText(prefs().getString("hush_download_video_path","DCIM/TikTok"));card.addView(video);
  EditText photo=new EditText(this);photo.setSingleLine(true);photo.setTextColor(Color.WHITE);photo.setHintTextColor(MUTED);photo.setHint("Photo folder (default DCIM/TikTok)");photo.setText(prefs().getString("hush_download_photo_path","DCIM/TikTok"));card.addView(photo);
  Button save=new Button(this);save.setText("Save download folders");save.setOnClickListener(v->{String a=video.getText().toString().trim(),b=photo.getText().toString().trim();if(!validFolder(a)||!validFolder(b)){Toast.makeText(this,"Use a relative folder under DCIM; '..' is not allowed.",Toast.LENGTH_LONG).show();return;}prefs().edit().putString("hush_download_video_path",a).putString("hush_download_photo_path",b).commit();exposePrefsToLsposed();Toast.makeText(this,"Download folders saved. Restart TikTok.",Toast.LENGTH_SHORT).show();});card.addView(save);
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private boolean validFolder(String s){if(s.isEmpty()||s.length()>180||s.contains("..")||s.startsWith("/")||s.contains("//"))return false;return s.matches("[A-Za-z0-9 _./-]+");}
 private void addSwitch(LinearLayout page,String title,String description,String key){
  LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(12),dp(14),dp(12));card.setBackground(bg(PANEL,14));
  LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);TextView name=txt(title,14,Color.WHITE,true);row.addView(name,new LinearLayout.LayoutParams(0,-2,1));Switch sw=new Switch(this);sw.setChecked(prefs().getBoolean(key,false));row.addView(sw);card.addView(row);
  TextView desc=txt(description,12,MUTED,false);desc.setPadding(0,dp(5),0,0);card.addView(desc);
  sw.setOnCheckedChangeListener((button,checked)->{prefs().edit().putBoolean(key,checked).commit();exposePrefsToLsposed(); });
  LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(8);page.addView(card,p);
 }
 private void build(){
  exposePrefsToLsposed();
  ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);
  LinearLayout page=new LinearLayout(this);page.setPadding(dp(18),dp(18),dp(18),dp(32));page.setOrientation(1);scroll.addView(page);
  TextView title=txt("HushLSP",24,Color.WHITE,true);page.addView(title);
  TextView sub=txt("TikTok 48.0.4 • Runtime controls only",13,MUTED,false);sub.setPadding(0,dp(5),0,dp(14));page.addView(sub);
  TextView info=txt("Only controls with runtime code are shown here. Some still require device testing; no reference-only placeholder entries remain.",13,Color.rgb(165,220,205),false);
  info.setPadding(dp(14),dp(12),dp(14),dp(12));info.setBackground(bg(PANEL,14));page.addView(info);
  addHookDiagnostics(page);
  addRuntimeSwitches(page);
  setContentView(scroll);
 }

}
