package com.stmicroelectronics.staudio;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.media.AudioDeviceInfo;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.stmicroelectronics.staudio.adapter.AudioAdapter;
import com.stmicroelectronics.staudio.data.AudioDetails;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements AudioAdapter.OnClickListener {

    private static final String TAG = "STAudio";
    // Limit scan of external storage to root and Music directories
    private final static String EXTERNAL_MUSIC_DIR_NAME = "Music";
    private final static String INTERNAL_RECORD_DIR_NAME = "Record";

    private AudioAdapter mAudioAdapter;

    private MediaPlayer mPlayer;
    private Uri mCurrentAudioUri;
    private float mPlaybackVolume = 1.0f;
    private static final float PLAYBACK_VOLUME_STEP = 0.1f;
    private static final float PLAYBACK_VOLUME_MIN = 0.1f;
    private static final float PLAYBACK_VOLUME_MAX = 1.0f;

    RecyclerView mAudioListView;
    SwipeRefreshLayout mSwipeRefreshView;
    TextView mAudioMsgView;
    TextView mPlaybackDeviceView;
    TextView mRecordingDeviceView;
    TextView mPlaybackVolumeView;

    CardView mRecordTitleView;
    LinearLayout mRecordCardView;

    EditText mRecordEditTextView;
    ImageButton mRecordButtonView;

    ImageButton mScanUsbButton;

    Handler mPositionUpdateHandler;

    private boolean mPrimaryStorageReadGranted = false;
    private boolean mRecordAudioGranted = false;

    private boolean mExternalAccessGranted = false;

    private MediaRecorder mMediaRecorder;
    private boolean mMediaRecorderStarted = false;
    private boolean mMediaRecorderState = false;
    private File mMediaRecorderFile;
    private boolean mMediaRecorderFilePrimary = false;

    private int mNbUSBDevices = 0;
    private boolean mNewUSBDeviceAttached = false;

    private final ActivityResultLauncher<Intent> mActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            new ActivityResultCallback<>() {
                @Override
                public void onActivityResult(ActivityResult result) {
                    mAudioAdapter.removeAllExternalItems();
                    List<UriPermission> list = getContentResolver().getPersistedUriPermissions();
                    if (! list.isEmpty()) {
                        for (UriPermission permission:list){
                            parseExternal(permission.getUri());
                        }
                    }

                    if (result.getResultCode() == Activity.RESULT_OK) {
                        Intent data = result.getData();
                        if (data != null) {
                            Uri treeUri = data.getData();
                            if (treeUri != null) {
                                getContentResolver().takePersistableUriPermission(treeUri,
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION |
                                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                                parseExternal(treeUri);
                                mExternalAccessGranted = true;
                            }
                        }
                        mNewUSBDeviceAttached = false;
                    }

                    if (mAudioAdapter.getItemCount() > 0) {
                        mAudioMsgView.setVisibility(View.GONE);
                    } else {
                        mAudioMsgView.setVisibility(View.VISIBLE);
                    }
                    mSwipeRefreshView.setRefreshing(false);
                }
            }
    );

    private final BroadcastReceiver mUsbReceiver = new BroadcastReceiver() {

        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();

            UsbDevice usbDevice = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice.class);

            if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                synchronized (this) {
                    if (usbDevice != null) {
                        for (int i = 0; i < usbDevice.getInterfaceCount(); i++) {
                            if (usbDevice.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_MASS_STORAGE) {
                                 mNbUSBDevices--;
                                 if (mNbUSBDevices < 0) {
                                     mNbUSBDevices = 0;
                                 }
                                 Log.d(TAG, "USB device (USB_CLASS_MASS_STORAGE) detached");
                            }
                        }
                    } else {
                        mNbUSBDevices =0;
                    }
                }
                if (mNbUSBDevices == 0) {
                    mScanUsbButton.setVisibility(View.INVISIBLE);
                    mAudioAdapter.removeAllExternalItems();
                }
            }

            if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                synchronized (this) {
                    if (usbDevice != null) {
                        for (int i = 0; i < usbDevice.getInterfaceCount(); i++) {
                            if (usbDevice.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_MASS_STORAGE) {
                                 mNbUSBDevices++;
                                 mNewUSBDeviceAttached = true;
                                 Log.d(TAG, "USB device (USB_CLASS_MASS_STORAGE) attached");
                            }
                        }
                    } else {
                        mNbUSBDevices=0;
                    }
                }
                if (mNbUSBDevices > 0) {
                    mScanUsbButton.setVisibility(View.VISIBLE);
                }
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        WindowInsetsControllerCompat windowInsetsController =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        // Request dark status bar icons for better contrast on light backgrounds.
        windowInsetsController.setAppearanceLightStatusBars(true);

        View rootView = findViewById(android.R.id.content);
        final int basePaddingLeft = rootView.getPaddingLeft();
        final int basePaddingTop = rootView.getPaddingTop();
        final int basePaddingRight = rootView.getPaddingRight();
        final int basePaddingBottom = rootView.getPaddingBottom();
        // Keep content below status/navigation bars on edge-to-edge enforced Android versions.
        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    basePaddingLeft + systemBars.left,
                    basePaddingTop + systemBars.top,
                    basePaddingRight + systemBars.right,
                    basePaddingBottom + systemBars.bottom
            );
            return insets;
        });
        ViewCompat.requestApplyInsets(rootView);

        mAudioListView = findViewById(R.id.audio_list);
        mSwipeRefreshView = findViewById(R.id.swipe_refresh_audio);
        mAudioMsgView = findViewById(R.id.audio_msg);
        mPlaybackDeviceView = findViewById(R.id.playback_device_status);
        mPlaybackVolumeView = findViewById(R.id.playback_volume_value);
        mRecordingDeviceView = findViewById(R.id.recording_device_status);
        mRecordTitleView = findViewById(R.id.record_title);
        mRecordCardView = findViewById(R.id.record_card);
        mRecordEditTextView = findViewById(R.id.record_edit);
        mRecordButtonView = findViewById(R.id.record_button);
        mScanUsbButton = findViewById(R.id.button_usb);

        // initialize the RecyclerView for audio list
        initRecycler();

        // initialize the refresh listener
        mSwipeRefreshView.setOnRefreshListener(() -> {
            mSwipeRefreshView.setRefreshing(true);
            mAudioAdapter.removeAllItems();
            parseInternal();
            parsePrimary();
            // just update from granted URI
            if (mExternalAccessGranted) {
                List<UriPermission> list = getContentResolver().getPersistedUriPermissions();
                for (UriPermission permission : list) {
                    parseExternal(permission.getUri());
                }
            }
            if (mAudioAdapter.getItemCount() > 0) {
                mAudioMsgView.setVisibility(View.GONE);
            } else {
                mAudioMsgView.setVisibility(View.VISIBLE);
            }
            mSwipeRefreshView.setRefreshing(false);
        });
        mSwipeRefreshView.setColorSchemeResources(R.color.colorPrimary, R.color.colorPrimaryDark, R.color.colorAccent);

        // Register an intent filter so we can get device attached/removed messages
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        registerReceiver(mUsbReceiver, filter);

        UsbManager usbManager = (UsbManager)getSystemService(Context.USB_SERVICE);
        if (usbManager != null) {
            HashMap<String, UsbDevice> deviceList = usbManager.getDeviceList();
            for (UsbDevice usbDevice : deviceList.values()) {
                for (int i = 0; i < usbDevice.getInterfaceCount(); i++) {
                    if (usbDevice.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_MASS_STORAGE) {
                        mNbUSBDevices++;
                    }
                }
            }
        }

        if (mNbUSBDevices > 0) {
            mScanUsbButton.setVisibility(View.VISIBLE);
        } else {
            mScanUsbButton.setVisibility(View.INVISIBLE);
        }

        // initialize media player
        initPlayer();
        updatePlaybackVolumeView();

        // parse internal storage (no permission required)
        parseInternal();

        // check if there is already some URI permissions granted
        if (! mExternalAccessGranted) {
            List<UriPermission> list = getContentResolver().getPersistedUriPermissions();
            if (! list.isEmpty()) {
                mExternalAccessGranted = true;
            }
        }

        // ask for external storage access
        checkPermission();

        // Handle back press using the modern OnBackPressedCallback API
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });
    }

    @Override
    protected void onDestroy() {
        if (mMediaRecorder != null) {
            mMediaRecorder.release();
            mMediaRecorder = null;
        }
        if (mPlayer != null) {
            mPlayer.release();
            mPlayer = null;
        }
        if (mPositionUpdateHandler != null) {
            mPositionUpdateHandler.removeCallbacksAndMessages(null);
        }
        unregisterReceiver(mUsbReceiver);
        super.onDestroy();
    }

    private void initRecycler() {
        mAudioAdapter = new AudioAdapter(this);
        mAudioListView.setAdapter(mAudioAdapter);
        DividerItemDecoration itemDecoration = new DividerItemDecoration(this,DividerItemDecoration.VERTICAL);
        Drawable itemDrawable = ContextCompat.getDrawable(this, R.drawable.itemdecoration);
        if (itemDrawable != null) {
            itemDecoration.setDrawable(itemDrawable);
        }
        mAudioListView.addItemDecoration(itemDecoration);
        mAudioListView.setLayoutManager(new LinearLayoutManager(this));
    }

    private final int REQUEST_PERMISSION_ST_AUDIO=1;

    private boolean isPermissionGranted(@NonNull String permission) {
        return ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void refreshAudioList() {
        mSwipeRefreshView.setRefreshing(true);
        mAudioAdapter.removeAllItems();
        parseInternal();
        parsePrimary();
        if (mExternalAccessGranted) {
            mAudioAdapter.removeAllExternalItems();
            List<UriPermission> list = getContentResolver().getPersistedUriPermissions();
            for (UriPermission permission : list) {
                parseExternal(permission.getUri());
            }
        }
        if (mAudioAdapter.getItemCount() > 0) {
            mAudioMsgView.setVisibility(View.GONE);
        } else {
            mAudioMsgView.setVisibility(View.VISIBLE);
        }
        mSwipeRefreshView.setRefreshing(false);
    }

    private void checkPermission() {
        ArrayList<String> missingPermissions = new ArrayList<>();
        if (!isPermissionGranted(Manifest.permission.READ_MEDIA_AUDIO)) {
            missingPermissions.add(Manifest.permission.READ_MEDIA_AUDIO);
        }
        if (!isPermissionGranted(Manifest.permission.RECORD_AUDIO)) {
            missingPermissions.add(Manifest.permission.RECORD_AUDIO);
        }

        if (!missingPermissions.isEmpty()) {
            ActivityCompat.requestPermissions(
                    MainActivity.this,
                    missingPermissions.toArray(new String[0]),
                    REQUEST_PERMISSION_ST_AUDIO
            );
        } else {
            mPrimaryStorageReadGranted = true;
            mRecordAudioGranted = true;
            Log.d(TAG, "Runtime permissions already granted");
            refreshAudioList();
            mRecordTitleView.setVisibility(View.VISIBLE);
            mRecordCardView.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_PERMISSION_ST_AUDIO) {
            if (grantResults.length > 0) {
                mPrimaryStorageReadGranted = isPermissionGranted(Manifest.permission.READ_MEDIA_AUDIO);
                mRecordAudioGranted = isPermissionGranted(Manifest.permission.RECORD_AUDIO);
                refreshAudioList();

                if (mRecordAudioGranted) {
                    mRecordTitleView.setVisibility(View.VISIBLE);
                    mRecordCardView.setVisibility(View.VISIBLE);
                } else {
                    mRecordTitleView.setVisibility(View.GONE);
                    mRecordCardView.setVisibility(View.GONE);
                }
            }
        }
    }

    public void scanExternal(View view) {
        mSwipeRefreshView.setRefreshing(true);
        List<UriPermission> list = getContentResolver().getPersistedUriPermissions();
        if (list.isEmpty() || ! mAudioAdapter.isPermissionGranted(list) || mNewUSBDeviceAttached) {
            // At least one element in list not granted (or list empty)
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            mActivityResultLauncher.launch(intent);
        } else {
            mAudioAdapter.removeAllExternalItems();
            for (UriPermission permission:list){
                parseExternal(permission.getUri());
            }

            if (mAudioAdapter.getItemCount() > 0) {
                mAudioMsgView.setVisibility(View.GONE);
            } else {
                mAudioMsgView.setVisibility(View.VISIBLE);
            }
            mSwipeRefreshView.setRefreshing(false);
        }
    }

    private void parseExternal(Uri treeUri) {
        if (checkExternalStorageExists(treeUri)) {
            DocumentFile pickedDir = DocumentFile.fromTreeUri(this, treeUri);
            // List all existing files inside picked directory
            if (pickedDir != null && pickedDir.exists()) {
                Toast.makeText(this, "Parse USB root directory", Toast.LENGTH_SHORT).show();
                ArrayList<AudioDetails> audioList = new ArrayList<>();
                for (DocumentFile file : pickedDir.listFiles()) {
                    if (!file.isDirectory()) {
                         if (isAudioFile(file)) {
                             Log.d(TAG, "File available " + file.getName());
                             AudioDetails audio = new AudioDetails();
                            audio.setAudioName(file.getName());
                            audio.setAudioUri(file.getUri());
                            audio.setAudioUriPermission(treeUri);
                            audio.setVolume(AudioDetails.AUDIO_VOLUME_EXTERNAL);

                            try {
                                ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(file.getUri(), "r");
                                if (fd != null) {
                                    FileDescriptor descriptor = fd.getFileDescriptor();
                                    try (FileInputStream is = new FileInputStream(descriptor)) {
                                        try (MediaMetadataRetriever mmr = new MediaMetadataRetriever()) {
                                            mmr.setDataSource(is.getFD());
                                            audio.setAudioDuration(getMetadataDuration(mmr));
                                             audio.setAudioArtist(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                                             String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                                             if (title != null && !title.isEmpty()) {
                                                 audio.setAudioName(title);
                                             }
                                         }
                                     } catch (Exception e) {
                                         Log.e(TAG, "File not available : " + e.getMessage());
                                         audio.setAudioArtist(null);
                                     }

                                     try {
                                         fd.close();
                                     } catch (IOException e) {
                                         Log.e(TAG, "Error closing file descriptor", e);
                                     }
                                 }
                             } catch (FileNotFoundException e) {
                                 Log.e(TAG, "File not found", e);
                             }
                             audioList.add(audio);
                         }
                     } else {
                         if (file.getName() != null && file.getName().equals(EXTERNAL_MUSIC_DIR_NAME) && file.isDirectory()) {
                             Toast.makeText(this, "Parse USB " + EXTERNAL_MUSIC_DIR_NAME + " directory if exists", Toast.LENGTH_SHORT).show();
                             for (DocumentFile music : file.listFiles()) {
                                 if (!music.isDirectory()) {
                                     if (isAudioFile(music)) {
                                         Log.d(TAG, "File available " + music.getName());
                                        AudioDetails audio = new AudioDetails();
                                        audio.setAudioName(music.getName());
                                        audio.setAudioUri(music.getUri());
                                        audio.setAudioUriPermission(treeUri);
                                        audio.setVolume(AudioDetails.AUDIO_VOLUME_EXTERNAL);

                                        try {
                                            ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(music.getUri(), "r");
                                            if (fd != null) {
                                                FileDescriptor descriptor = fd.getFileDescriptor();
                                                try (FileInputStream is = new FileInputStream(descriptor)) {
                                                    try (MediaMetadataRetriever mmr = new MediaMetadataRetriever()) {
                                                        mmr.setDataSource(is.getFD());
                                                        audio.setAudioDuration(getMetadataDuration(mmr));
                                                         audio.setAudioArtist(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                                                         String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                                                         if (title != null && !title.isEmpty()) {
                                                             audio.setAudioName(title);
                                                         }
                                                     }
                                                  } catch (Exception e) {
                                                      Log.e(TAG, "File not available : " + e.getMessage());
                                                      audio.setAudioArtist(null);
                                                  }

                                                  try {
                                                      fd.close();
                                                  } catch (IOException e) {
                                                      Log.e(TAG, "Error closing file descriptor", e);
                                                  }
                                              }

                                          } catch (FileNotFoundException e) {
                                              Log.e(TAG, "File not found", e);
                                              audio.setAudioArtist(null);
                                          }
                                         audioList.add(audio);
                                     }
                                 }
                             }
                         }
                     }
                 }
                 if (!audioList.isEmpty()) {
                     mAudioAdapter.addItems(audioList);
                 }
             }
         }
     }

     private void parsePrimary(){

        if (mPrimaryStorageReadGranted && isPrimaryAvailable()) {

            ContentResolver contentResolver = getContentResolver();
            Uri volumeUri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Cursor cursor = contentResolver.query(volumeUri,
                      getAudioProjection(), null, null,null);

            if (cursor != null) {
                if (cursor.moveToFirst()) {
                    ArrayList<AudioDetails> audioList = new ArrayList<>();
                    do {
                        AudioDetails audio = new AudioDetails();

                        int id = cursor.getInt(0);
                        audio.setAudioUri(Uri.withAppendedPath(volumeUri,Integer.toString(id)));

                        audio.setAudioName(cursor.getString(1));
                        audio.setAudioDuration(cursor.getLong(2));

                        audio.setAudioArtist(cursor.getString(3));

                        // no associated permission URI for primary (generic external storage access used)
                        audio.setAudioUriPermission(null);
                        audio.setVolume(AudioDetails.AUDIO_VOLUME_EXTERNAL_PRIMARY);

                        audioList.add(audio);
                    } while (cursor.moveToNext());

                    if(! audioList.isEmpty()) {
                        mAudioAdapter.addItems(audioList);
                    }
                }
                cursor.close();
            }
        }
    }

    private void parseInternal() {
        File folder = new File(getFilesDir() + "/" + INTERNAL_RECORD_DIR_NAME);
        if (folder.exists()) {
            DocumentFile document = DocumentFile.fromFile(folder);
            ArrayList<AudioDetails> audioList = new ArrayList<>();
            for (DocumentFile file : document.listFiles()) {
                if (file.isFile()) {
                    AudioDetails audio = new AudioDetails();
                    audio.setAudioUri(file.getUri());
                    audio.setVolume(AudioDetails.AUDIO_VOLUME_INTERNAL);

                    try {
                        ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(file.getUri(), "r");
                        if (fd != null) {
                            FileDescriptor descriptor = fd.getFileDescriptor();
                            try (FileInputStream is = new FileInputStream(descriptor)) {
                                try (MediaMetadataRetriever mmr = new MediaMetadataRetriever()) {
                                    mmr.setDataSource(is.getFD());
                                    audio.setAudioDuration(getMetadataDuration(mmr));
                                    audio.setAudioArtist(mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST));
                                    String title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
                                    if (title != null && !title.isEmpty()) {
                                        audio.setAudioName(title);
                                    } else {
                                     audio.setAudioName(file.getName());
                                 }
                             }
                         } catch (Exception e) {
                             Log.e(TAG, "File not available : " + e.getMessage());
                             audio.setAudioName(file.getName());
                         }

                         audioList.add(audio);

                             try {
                                 fd.close();
                             } catch (IOException e) {
                                 Log.e(TAG, "Error closing file descriptor", e);
                             }
                         }
                     } catch (FileNotFoundException e) {
                         Log.e(TAG, "File not found", e);
                     }
                }
            }

            if (!audioList.isEmpty()) {
                mAudioAdapter.addItems(audioList);
            }
        }
    }

    private boolean isPrimaryAvailable() {
        String state = Environment.getExternalStorageState();
        return state.equals(Environment.MEDIA_MOUNTED);
    }

    private boolean isAudioFile(DocumentFile file) {
        ContentResolver cr = getContentResolver();
        String type = cr.getType(file.getUri());
        return type != null && type.startsWith("audio");
    }

    private String[] getAudioProjection() {
        return new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.TITLE,
                MediaStore.Audio.AudioColumns.DURATION,
                MediaStore.Audio.AudioColumns.ARTIST
        };

    }

    private long getMetadataDuration(@NonNull MediaMetadataRetriever mmr) {
        String duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
        if (duration == null || duration.isEmpty()) {
            return 0L;
        }
        try {
            return Long.parseLong(duration);
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid duration metadata: " + duration, e);
            return 0L;
        }
    }

    private void applyPlaybackVolume() {
        if (mPlayer != null) {
            mPlayer.setVolume(mPlaybackVolume, mPlaybackVolume);
        }
    }

    private void adjustPlaybackVolume(float delta) {
        mPlaybackVolume = Math.max(PLAYBACK_VOLUME_MIN, Math.min(PLAYBACK_VOLUME_MAX, mPlaybackVolume + delta));
        applyPlaybackVolume();
        updatePlaybackVolumeView();
    }

    private void updatePlaybackVolumeView() {
        if (mPlaybackVolumeView != null) {
            int volumeLevel = Math.max(1, Math.min(10, Math.round(mPlaybackVolume * 10f)));
            mPlaybackVolumeView.setText(String.valueOf(volumeLevel));
        }
    }

    private void initPlayer() {
        mPlayer = new MediaPlayer();

        mPositionUpdateHandler = new Handler(Looper.getMainLooper());
        updatePlaybackDeviceStatus(getString(R.string.device_status_not_active));
        startPositionUpdate();
    }

    private void startPositionUpdate() {
        mPositionUpdateHandler.postDelayed(() -> {
            if (mPlayer.isPlaying()) {
                mAudioAdapter.updatePosition(mAudioListView, mPlayer.getCurrentPosition());
                updatePlaybackDeviceStatus("playing");
            }
            startPositionUpdate();
        }, 1000);
    }

    private String describeAudioDevice(AudioDeviceInfo device) {
        if (device == null) {
            return getString(R.string.device_status_unknown);
        }

        String typeLabel;
        switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                typeLabel = "Speaker";
                break;
            case AudioDeviceInfo.TYPE_BUILTIN_EARPIECE:
                typeLabel = "Earpiece";
                break;
            case AudioDeviceInfo.TYPE_BUILTIN_MIC:
                typeLabel = "Built-in mic";
                break;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                typeLabel = "Wired headset";
                break;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                typeLabel = "Wired headphones";
                break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                typeLabel = "Bluetooth headset";
                break;
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                typeLabel = "Bluetooth speaker";
                break;
            case AudioDeviceInfo.TYPE_USB_DEVICE:
                typeLabel = "USB device";
                break;
            case AudioDeviceInfo.TYPE_USB_HEADSET:
                typeLabel = "USB headset";
                break;
            case AudioDeviceInfo.TYPE_HDMI:
                typeLabel = "HDMI";
                break;
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
                typeLabel = "Analog line";
                break;
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:
                typeLabel = "Digital line";
                break;
            case AudioDeviceInfo.TYPE_DOCK:
                typeLabel = "Dock";
                break;
            case AudioDeviceInfo.TYPE_FM:
                typeLabel = "FM";
                break;
            default:
                typeLabel = "Device type " + device.getType();
                break;
        }

        return typeLabel;
    }

    private void updatePlaybackDeviceStatus(String state) {
        if (mPlaybackDeviceView == null) {
            return;
        }

        if (getString(R.string.device_status_not_active).equals(state)) {
            mPlaybackDeviceView.setText(getString(R.string.playback_device_status, state));
            return;
        }

        String routedDevice = getString(R.string.device_status_unknown);
        if (mPlayer != null) {
            AudioDeviceInfo device = mPlayer.getRoutedDevice();
            if (device != null) {
                routedDevice = describeAudioDevice(device);
            }
        }
        mPlaybackDeviceView.setText(getString(R.string.playback_device_status, routedDevice + " (" + state + ")"));
    }

    private void updateRecordingDeviceStatus(String state) {
        if (mRecordingDeviceView == null) {
            return;
        }

        if (getString(R.string.device_status_not_active).equals(state)) {
            mRecordingDeviceView.setText(getString(R.string.recording_device_status, state));
            return;
        }

        String routedDevice = getString(R.string.device_status_unknown);
        if (mMediaRecorder != null) {
            AudioDeviceInfo device = mMediaRecorder.getRoutedDevice();
            if (device != null) {
                routedDevice = describeAudioDevice(device);
            }
        }
        mRecordingDeviceView.setText(getString(R.string.recording_device_status, routedDevice + " (" + state + ")"));
    }

    private boolean isStorageAvailable(AudioDetails audio) {
        if (audio.isVolumePrimary()) {
            if(! isPrimaryAvailable()) {
                Toast.makeText(this, "External primary storage no more available (SD card), remove all associated files from list", Toast.LENGTH_SHORT).show();
                mAudioAdapter.removeAllPrimaryItems();
                return false;
            }
            return true;
        }
        if (audio.isVolumeExternal()) {
            if (! checkExternalStorageExists(audio.getAudioUriPermission())) {
                Toast.makeText(this, "External storage no more available (USB key), remove all associated files from list", Toast.LENGTH_SHORT).show();
                mAudioAdapter.removeAllExternalItems();
                getContentResolver().releasePersistableUriPermission(audio.getAudioUriPermission(),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION |
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                mExternalAccessGranted = false;
                return false;
            } else {
                return true;
            }
        }
        return true;
    }

    private boolean checkExternalStorageExists(Uri permission) {
        StorageManager storageManager = (StorageManager) getSystemService(STORAGE_SERVICE);
        if (storageManager != null) {
            List<StorageVolume> volumes = storageManager.getStorageVolumes();
            for (StorageVolume v:volumes){
                if (!v.isPrimary()) {
                    String desc = v.getUuid();
                    String volume = permission.getLastPathSegment();
                    if (desc != null && volume != null && volume.startsWith(desc)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void onClick(AudioDetails audio, boolean togglePlay) {
        if (audio != null) {
            if (isStorageAvailable(audio)) {
                Uri audioUri = audio.getAudioUri();
                if (togglePlay) {
                    if (!audioUri.equals(mCurrentAudioUri)) {
                        mPlayer.reset();
                        mCurrentAudioUri = audioUri;
                        try {
                             mPlayer.setOnErrorListener((mp, what, extra) -> {
                                 Log.e(TAG, "MediaPlayer error what " + what + " extra " + extra);
                                 mAudioAdapter.removeItem(mCurrentAudioUri);
                                 mAudioAdapter.resetPlayer();
                                 mCurrentAudioUri = null;
                                 updatePlaybackDeviceStatus(getString(R.string.device_status_not_active));
                                 mp.reset();
                                 return true;
                             });

                             mPlayer.setOnCompletionListener(mp -> {
                                 Log.d(TAG, "Audio Playback END");
                                 mCurrentAudioUri = null;
                                 updatePlaybackDeviceStatus(getString(R.string.device_status_not_active));
                                 mAudioAdapter.playerCompletion(mAudioListView);
                             });

                            mPlayer.setDataSource(getApplicationContext(), audioUri);
                            mPlayer.prepare();
                            applyPlaybackVolume();

                            mAudioAdapter.hidePreviousPosition(mAudioListView);
                            mAudioAdapter.updateDuration(mAudioListView, mPlayer.getDuration());
                            mAudioAdapter.updatePosition(mAudioListView, mPlayer.getCurrentPosition());

                         } catch (IOException e) {
                             Log.e(TAG, "Error setting media player data source", e);
                             return;
                         }
                     }

                     Log.d(TAG, "Audio Playback START");
                     mPlayer.start();
                      updatePlaybackDeviceStatus("playing");
                      mPositionUpdateHandler.postDelayed(() -> {
                          if (mPlayer != null && mPlayer.isPlaying()) {
                              updatePlaybackDeviceStatus("playing");
                          }
                      }, 250);
                 } else {
                     if (mPlayer.isPlaying()) {
                         // consider that it's always a togglePlay on current URI (not checked again)
                         Log.d(TAG, "Audio Playback PAUSE");
                         mPlayer.pause();
                          updatePlaybackDeviceStatus("paused");
                    }
                }
            } else {
                if ((togglePlay)  && (! audio.getAudioUri().equals(mCurrentAudioUri))){
                    mAudioAdapter.hidePreviousPosition(mAudioListView);
                    mAudioAdapter.updatePosition(mAudioListView,0);
                    mAudioAdapter.resetPlayer();
                }
            }

        } else {
            Toast.makeText(this, "only one playback possible at once currently", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onSeek(AudioDetails audio, int position) {
        if (audio == null || mPlayer == null || mCurrentAudioUri == null) {
            return;
        }

        Uri audioUri = audio.getAudioUri();
        if (!mCurrentAudioUri.equals(audioUri)) {
            return;
        }

        int safePosition = Math.max(position, 0);
        mPlayer.seekTo(safePosition);
        mAudioAdapter.updatePosition(mAudioListView, safePosition);

        if (mPlayer.isPlaying()) {
            updatePlaybackDeviceStatus("playing");
        } else {
            updatePlaybackDeviceStatus("paused");
        }
    }

    public void increasePlaybackVolume(View view) {
        adjustPlaybackVolume(PLAYBACK_VOLUME_STEP);
    }

    public void decreasePlaybackVolume(View view) {
        adjustPlaybackVolume(-PLAYBACK_VOLUME_STEP);
    }

    @Override
    public void onDelete(AudioDetails audio) {
        Uri audioUri = audio.getAudioUri();
        if (isPrimaryAvailable() && audio.isVolumePrimary()) {
            Toast.makeText(this, "File " + audio.getAudioName() + " deleted", Toast.LENGTH_SHORT).show();
            mAudioAdapter.removeItem(audioUri);
            // TODO use ContentUris.parseId(audioUri) instead returning id from Uri (Long format)
            removeFromMediaStore(audioUri.getLastPathSegment());
        }
        if (audio.isVolumeInternal()) {
            if (audioUri.getPath() != null) {
                File delete = new File(audioUri.getPath());
                if (delete.exists()) {
                    if (delete.delete()) {
                        mAudioAdapter.removeItem(audioUri);
                        Toast.makeText(this, "File " + audio.getAudioName() + " deleted", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        }

        if (mAudioAdapter.getItemCount() > 0) {
            mAudioMsgView.setVisibility(View.GONE);
        } else {
            mAudioMsgView.setVisibility(View.VISIBLE);
        }
    }

    private String now2DateTime () {
        Date date = Calendar.getInstance().getTime();
        SimpleDateFormat formatter = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US);
        return formatter.format(date);
    }

    private void resetRecordingUi() {
        mRecordEditTextView.setText(R.string.default_record_name);
        mRecordEditTextView.setEnabled(true);
        mRecordButtonView.setImageResource(R.drawable.ic_record_white);
        mMediaRecorderState = false;
        mMediaRecorderStarted = false;
    }

    private void releaseMediaRecorder() {
        if (mMediaRecorder != null) {
            try {
                mMediaRecorder.reset();
            } catch (RuntimeException e) {
                Log.w(TAG, "Media Recorder reset error: " + e.getMessage(), e);
            }
            mMediaRecorder.release();
            mMediaRecorder = null;
        }
        updateRecordingDeviceStatus(getString(R.string.device_status_not_active));
    }

    private void discardRecordedFile() {
        if (mMediaRecorderFile != null && mMediaRecorderFile.exists() && !mMediaRecorderFile.delete()) {
            Log.e(TAG, "Not possible to delete file");
        }
    }

    private void cleanupRecordingSession(boolean deleteFile) {
        if (deleteFile) {
            discardRecordedFile();
        }
        releaseMediaRecorder();
        resetRecordingUi();
        mMediaRecorderFile = null;
        mMediaRecorderFilePrimary = false;
        updateRecordingDeviceStatus(getString(R.string.device_status_not_active));
    }

    public void toggleRecord(View view) {
        String fileName = mRecordEditTextView.getText().toString();
        if (!fileName.isEmpty()) {

            // Add date to insure unique name for file
            String fullName = fileName.concat("_staudio_").concat(now2DateTime()).concat(".m4a");

            if (mMediaRecorder == null) {
                mMediaRecorder = new MediaRecorder(this);
            }

            if (!mMediaRecorderState) {
                mRecordEditTextView.setEnabled(false);
                mMediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
                mMediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
                if (isPrimaryAvailable()) {
                    File[] directories = getExternalMediaDirs();
                    if (directories.length > 0) {
                        mMediaRecorderFile = new File(directories[0], fullName);
                    } else {
                         Log.e(TAG, "No media directory available in primary storage");
                         cleanupRecordingSession(false);
                         return;
                    }
                    mMediaRecorderFilePrimary = true;
                } else {
                    File folder = new File(getFilesDir() + "/" + INTERNAL_RECORD_DIR_NAME);
                    if (!folder.exists()) {
                        if (folder.mkdirs()) {
                            Log.d(TAG, "Internal storage directory created: " + folder.getName());
                        } else {
                            Log.e(TAG, "Unable to create internal recording directory");
                            cleanupRecordingSession(false);
                            return;
                        }
                    }
                    mMediaRecorderFile = new File(folder, fullName);
                    mMediaRecorderFilePrimary = false;
                }
                mMediaRecorder.setOutputFile(mMediaRecorderFile);
                mMediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);

                try {
                    mMediaRecorder.prepare();
                    mMediaRecorder.start();
                    mMediaRecorderState = true;

                    mRecordButtonView.setImageResource(R.drawable.ic_pause_white);
                    mMediaRecorderStarted = true;
                    updateRecordingDeviceStatus("recording");
                    mPositionUpdateHandler.postDelayed(() -> {
                        if (mMediaRecorder != null && mMediaRecorderState && mMediaRecorderStarted) {
                            updateRecordingDeviceStatus("recording");
                        }
                    }, 250);
                  } catch (IOException | RuntimeException e) {
                      Log.e(TAG, "Media Recorder prepare error: " + e.getMessage(), e);
                      cleanupRecordingSession(true);
                  }
            } else {
                if (!mMediaRecorderStarted) {
                    mMediaRecorder.resume();
                    mRecordButtonView.setImageResource(R.drawable.ic_pause_white);
                    mMediaRecorderStarted = true;
                    updateRecordingDeviceStatus("recording");
                } else {
                    mMediaRecorder.pause();
                    mRecordButtonView.setImageResource(R.drawable.ic_record_white);
                    mMediaRecorderStarted = false;
                    updateRecordingDeviceStatus("paused");
                }
            }

        } else {
            Toast.makeText(this, "Please enter a file name", Toast.LENGTH_LONG).show();
        }
    }

    public void cancelRecord(View view) {
        if (mMediaRecorder != null && mMediaRecorderState && mMediaRecorderFile != null) {
            try {
                if (mMediaRecorderStarted) {
                    mMediaRecorder.pause();
                    mRecordButtonView.setImageResource(R.drawable.ic_record_white);
                    mMediaRecorderStarted = false;
                }
                mMediaRecorder.stop();
            } catch (RuntimeException e) {
                Log.e(TAG, "Media Recorder stop error: " + e.getMessage(), e);
            } finally {
                cleanupRecordingSession(true);
            }
            Toast.makeText(this, "Record canceled", Toast.LENGTH_SHORT).show();
        } else {
            cleanupRecordingSession(true);
        }
     }

    public void saveRecord(View view) {
        if (mMediaRecorder == null || !mMediaRecorderState || mMediaRecorderFile == null) {
            Toast.makeText(this, "No active recording to save", Toast.LENGTH_SHORT).show();
            cleanupRecordingSession(true);
            return;
        }

        try {
            if (mMediaRecorderStarted) {
                mMediaRecorder.pause();
                mRecordButtonView.setImageResource(R.drawable.ic_record_white);
                mMediaRecorderStarted = false;
            }

            mMediaRecorder.stop();
        } catch (RuntimeException e) {
            Log.e(TAG, "Media Recorder stop error: " + e.getMessage(), e);
            Toast.makeText(this, "Recording failed. Nothing to save.", Toast.LENGTH_SHORT).show();
            cleanupRecordingSession(true);
            return;
        } finally {
            releaseMediaRecorder();
        }

        if (mMediaRecorderFile.exists() && mMediaRecorderFile.length() > 0) {
            if (mMediaRecorderFilePrimary) {
                addInMediaStore();
            } else {
                AudioDetails audio = new AudioDetails();

                DocumentFile file = DocumentFile.fromFile(mMediaRecorderFile);
                audio.setAudioUri(file.getUri());
                audio.setAudioName(file.getName());

                // no associated permission URI for internal
                audio.setAudioUriPermission(null);
                audio.setVolume(AudioDetails.AUDIO_VOLUME_INTERNAL);

                mAudioAdapter.addItem(audio);
                mAudioMsgView.setVisibility(View.GONE);
            }
        } else {
            Log.e(TAG, "Recording is empty or missing, discarding file");
            Toast.makeText(this, "No audio captured. Recording discarded.", Toast.LENGTH_SHORT).show();
            discardRecordedFile();
        }

        resetRecordingUi();
        mMediaRecorderFile = null;
        mMediaRecorderFilePrimary = false;
    }

    private void removeFromMediaStore(String id){
        getContentResolver().delete(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), MediaStore.MediaColumns._ID + " = ?",new String[]{id});
    }

    private void addInMediaStore(){
        if ((mMediaRecorderFile != null) && (mMediaRecorderFile.length() > 0)) {
            MediaScannerWrapper wrapper = new MediaScannerWrapper(getApplicationContext(), mMediaRecorderFile.getAbsolutePath(), "audio/mp4a-latm");
            wrapper.scan();
        }
    }

    private void addInList(String filePath) {

        if (filePath == null) {
            Log.e(TAG, "Cannot add scanned audio to list: file path is null");
            return;
        }

        ContentResolver contentResolver = getContentResolver();
        Uri volumeUri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);

        // remove extension (not part of title)
        String fileName = new File(filePath).getName();
        int dotIndex = fileName.lastIndexOf('.');
        String title = (dotIndex > 0) ? fileName.substring(0, dotIndex) : fileName;

        Cursor cursor = contentResolver.query(volumeUri,
                getAudioProjection(), MediaStore.MediaColumns.TITLE + " = ?", new String[]{title},null);

        if (cursor != null) {
            if (cursor.moveToFirst()) {
                AudioDetails audio = new AudioDetails();

                int id = cursor.getInt(0);
                audio.setAudioUri(Uri.withAppendedPath(volumeUri, Integer.toString(id)));

                audio.setAudioName(cursor.getString(1));
                audio.setAudioDuration(cursor.getLong(2));

                audio.setAudioArtist(cursor.getString(3));

                // no associated permission URI for primary (generic external storage access used)
                audio.setAudioUriPermission(null);
                audio.setVolume(AudioDetails.AUDIO_VOLUME_EXTERNAL_PRIMARY);

                mAudioAdapter.addItem(audio);
                mAudioMsgView.setVisibility(View.GONE);
            }
            cursor.close();
        }
    }

    public class MediaScannerWrapper implements MediaScannerConnection.MediaScannerConnectionClient {

        private final MediaScannerConnection mConnection;
        private final String mPath;
        private final String mMimeType;

        MediaScannerWrapper(Context ctx, String filePath, String mime){
            mPath = filePath;
            mMimeType = mime;
            mConnection = new MediaScannerConnection(ctx, this);
        }

        void scan(){
            mConnection.connect();
        }

         @Override
         public void onMediaScannerConnected() {
             mConnection.scanFile(mPath, mMimeType);
             Log.d(TAG, "Media file scanned: " + mPath);
         }

        @Override
        public void onScanCompleted(String arg0, Uri arg1) {
            runOnUiThread(() -> addInList(arg0));
        }
    }
}
