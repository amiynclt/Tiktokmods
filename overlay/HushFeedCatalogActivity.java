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
 private LinearLayout list; private EditText search; private String category="All"; private final List<View> rows=new ArrayList<>(); private final List<String[]> data=new ArrayList<>();
 @Override public void onCreate(Bundle b){super.onCreate(b);getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);for(String[] e:HushFeedCatalog.ITEMS)data.add(e);build();}
 private int dp(float x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
 private GradientDrawable bg(int c,int r){GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));d.setStroke(dp(1),Color.rgb(42,53,73));return d;}
 private TextView txt(String s,int z,int c,boolean bold){TextView t=new TextView(this);t.setText(s);t.setTextSize(z);t.setTextColor(c);if(bold)t.setTypeface(null,Typeface.BOLD);return t;}
 
 private android.content.SharedPreferences prefs(){return getSharedPreferences("io.hushlsp_preferences",MODE_PRIVATE);}
 private void exposePrefsToLsposed(){try{java.io.File f=new java.io.File(getApplicationInfo().dataDir+"/shared_prefs/io.hushlsp_preferences.xml");f.setReadable(true,false);}catch(Throwable ignored){}}
 private void addRuntimeSwitches(LinearLayout page){
  TextView heading=txt("ACTIVE RUNTIME PORTS — INTERFACE",12,ACCENT,true);heading.setPadding(0,dp(18),0,dp(8));page.addView(heading);
  addSwitch(page,"Turn off screen transitions","Removes TikTok's screen-to-screen animations. In-feed swipes are not changed.","hush_interface_no_transitions");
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
  TextView downloads=txt("ACTIVE RUNTIME PORTS — DOWNLOADS",12,ACCENT,true);downloads.setPadding(0,dp(18),0,dp(8));page.addView(downloads);
  addSwitch(page,"Allow screenshots and Circle to Search","Prevents TikTok windows from applying Android FLAG_SECURE, allowing screenshots and screen capture. Restart TikTok after changing this setting.","hush_download_allow_screen_capture");
  addFolderControls(page);
  addSwitch(page,"Prefer watermark-free download URL","Redirects TikTok video saves to its own clean-download address when TikTok 48.0.4 exposes it. This does not guarantee creator-restricted downloads or remove a watermark already embedded in the media.","hush_download_no_watermark");
  addSwitch(page,"Save original photo posts","Intercepts TikTok's photo-save job when its runtime signature is detected and downloads the selected still images, preferring TikTok's no-watermark image URLs. Live-photo/video selections remain native.","hush_download_original_photos");
  addSwitch(page,"Save stories by long-press","Adds a long-press save action to the story play-area view and downloads a video rendition to DCIM/TikTok. This initial runtime port supports video stories; photo stories and picker/share-sheet saving are not included.","hush_download_save_story");
  addSwitch(page,"Allow Duet and Stitch","Relaxes creator friends-only restrictions on Duet and Stitch. Commercial restrictions, private posts and other independent TikTok restrictions remain in force.","hush_download_allow_duet_stitch");
  addSwitch(page,"Allow Add to Story","Relaxes the creator's content-reuse permission for Add to Story. TikTok may still reject private, expired or otherwise ineligible posts.","hush_download_allow_add_to_story");
  addDownloadOptions(page);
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
 private void build(){exposePrefsToLsposed();ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(BG);LinearLayout page=new LinearLayout(this);page.setPadding(dp(18),dp(18),dp(18),dp(32));page.setOrientation(1);scroll.addView(page);
 TextView title=txt("HushFeed feature library",23,Color.WHITE,true);page.addView(title);TextView sub=txt("Upstream "+HushFeedCatalog.VERSION+" • "+data.size()+" patches • TikTok 48.0.4",12,MUTED,false);sub.setPadding(0,dp(5),0,dp(14));page.addView(sub);
 TextView warning=txt("PORT STATUS — The controls above are implemented runtime ports. The library below is the upstream HushFeed reference; entries without an active control are not implemented.",13,Color.rgb(255,210,140),false);warning.setPadding(dp(14),dp(12),dp(14),dp(12));warning.setBackground(bg(Color.rgb(44,34,23),14));page.addView(warning);addRuntimeSwitches(page);
 search=new EditText(this);search.setSingleLine(true);search.setTextColor(Color.WHITE);search.setHintTextColor(MUTED);search.setHint("Search all HushFeed features");search.setBackground(bg(PANEL,13));search.setPadding(dp(14),0,dp(14),0);LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(48));sp.topMargin=dp(14);page.addView(search,sp);
 HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);LinearLayout chips=new LinearLayout(this);chips.setPadding(0,dp(12),0,dp(12));String[] cats={"All","Interface","Privacy","Inbox","Downloads","Feed","Interaction","Playback","Performance","Comments","Settings","Search"};for(String c:cats){TextView chip=txt(c,12,Color.WHITE,true);chip.setGravity(Gravity.CENTER);chip.setPadding(dp(13),dp(9),dp(13),dp(9));chip.setBackground(bg(c.equals("All")?Color.rgb(28,92,83):PANEL,22));LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=dp(7);chips.addView(chip,cp);chip.setOnClickListener(v->{category=c;refresh();});}hs.addView(chips);page.addView(hs);
 list=new LinearLayout(this);list.setOrientation(1);page.addView(list);setContentView(scroll);
 search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){refresh();}public void afterTextChanged(Editable e){}});refresh();}
 private void refresh(){list.removeAllViews();String q=search.getText().toString().toLowerCase(Locale.ROOT);Map<String,List<String[]>> groups=new LinkedHashMap<>();for(String[] e:data){if(!category.equals("All")&&!category.equals(e[1]))continue;if(!q.isEmpty()&&!e[0].toLowerCase(Locale.ROOT).contains(q)&&!e[2].toLowerCase(Locale.ROOT).contains(q)&&!e[1].toLowerCase(Locale.ROOT).contains(q))continue;groups.computeIfAbsent(e[1],k->new ArrayList<>()).add(e);}for(Map.Entry<String,List<String[]>> g:groups.entrySet()){LinearLayout card=new LinearLayout(this);card.setOrientation(1);card.setPadding(dp(14),dp(14),dp(14),dp(8));card.setBackground(bg(PANEL,16));TextView head=txt(g.getKey().toUpperCase(Locale.ROOT)+"  •  "+g.getValue().size(),11,ACCENT,true);card.addView(head);for(String[] e:g.getValue()){LinearLayout item=new LinearLayout(this);item.setOrientation(1);item.setPadding(0,dp(11),0,dp(11));item.addView(txt(e[0],14,Color.WHITE,true));TextView desc=txt(e[2],12,MUTED,false);desc.setPadding(0,dp(4),0,dp(6));item.addView(desc);TextView state=txt("NOT PORTED • no runtime hook",10,Color.rgb(255,190,125),true);item.addView(state);card.addView(item);View line=new View(this);line.setBackgroundColor(Color.rgb(43,52,69));card.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));}LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);list.addView(card,p);}}
}
