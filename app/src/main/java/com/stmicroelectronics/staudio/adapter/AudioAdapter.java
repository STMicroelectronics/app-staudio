package com.stmicroelectronics.staudio.adapter;

import android.content.Context;
import android.content.UriPermission;
import android.net.Uri;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.stmicroelectronics.staudio.R;
import com.stmicroelectronics.staudio.data.AudioDetails;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;


/**
 * Audio adapter
 */

public class AudioAdapter extends RecyclerView.Adapter<AudioAdapter.ViewHolder>{

    private static final String TAG = "STAudio";
    private final AudioAdapter.OnClickListener mListener;
    private final List<AudioDetails> arrayList = new ArrayList<>();

    public AudioAdapter(AudioAdapter.OnClickListener listener){
        mListener = listener;
    }
    private boolean mPlay = false;
    private int mPlayAdapterPosition = 0;
    private int mPlayPreviousAdapterPosition = 0;
    private int mCurrentPlaybackPositionMs = 0;
    private int mCurrentPlaybackDurationMs = 0;

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        Context context = parent.getContext();
        View view = LayoutInflater.from(context).inflate(R.layout.item_audio, parent,false);
        return new AudioAdapter.ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        AudioDetails audio = arrayList.get(position);
        if (audio.getAudioArtist() == null || audio.getAudioArtist().isEmpty()) {
            holder.audioTitle.setText(audio.getAudioName());
        } else {
            String audioTitle = audio.getAudioName() + " (" + audio.getAudioArtist() + ")";
            holder.audioTitle.setText(audioTitle);
        }

        if (audio.isVolumeExternal()) {
            holder.volumeType.setText(R.string.volume_external);
        } else if (audio.isVolumePrimary()) {
            holder.volumeType.setText(R.string.volume_primary);
        } else {
            holder.volumeType.setText(R.string.volume_internal);
        }

        int audioDuration = audio.getAudioDuration() != null ? audio.getAudioDuration().intValue() : 0;
        if (audioDuration > 0) {
            holder.audioSeekBar.setMax(audioDuration);
            holder.audioSeekBar.setVisibility(View.VISIBLE);
            holder.audioSeekBar.setEnabled(position == mPlayAdapterPosition && mCurrentPlaybackDurationMs > 0);
            holder.audioDuration.setText(getTimeString(audioDuration));
            holder.audioDuration.setVisibility(View.VISIBLE);
            if (position == mPlayAdapterPosition && mCurrentPlaybackDurationMs > 0) {
                holder.audioSeekBar.setProgress(Math.min(mCurrentPlaybackPositionMs, audioDuration));
                holder.audioPosition.setText(getTimeString(Math.min(mCurrentPlaybackPositionMs, audioDuration)));
                holder.audioPosition.setVisibility(View.VISIBLE);
            } else {
                holder.audioSeekBar.setProgress(0);
                holder.audioPosition.setText(getTimeString(0));
                holder.audioPosition.setVisibility(View.VISIBLE);
            }
        } else {
            holder.audioSeekBar.setProgress(0);
            holder.audioSeekBar.setEnabled(false);
            holder.audioSeekBar.setVisibility(View.INVISIBLE);
            holder.audioPosition.setVisibility(View.INVISIBLE);
            holder.audioDuration.setVisibility(View.INVISIBLE);
        }

        holder.togglePlay = true;
        holder.audioPlay.setImageResource(R.drawable.ic_play_arrow_white);

        if (audio.isRecordedFile()) {
            holder.audioDelete.setVisibility(View.VISIBLE);
        } else {
            holder.audioDelete.setVisibility(View.GONE);
        }
    }

    @Override
    public int getItemCount() {
        return arrayList.size();
    }

    private String getTimeString(int millis) {
        int hours = millis / (1000 * 60 * 60);
        int minutes = (millis % (1000 * 60 * 60)) / (1000 * 60);
        int seconds = ((millis % (1000 * 60 * 60)) % (1000 * 60)) / 1000;

        String time;
        if (hours > 0) {
            time = String.format(Locale.FRENCH, "%02d", hours) +
                    ":" +
                    String.format(Locale.FRENCH, "%02d", minutes) +
                    ":" +
                    String.format(Locale.FRENCH, "%02d", seconds);
        } else {
            time = String.format(Locale.FRENCH, "%02d", minutes) +
                    ":" +
                    String.format(Locale.FRENCH, "%02d", seconds);
        }

        return time;
    }

    public boolean isPermissionGranted (List<UriPermission> permissionList) {
        for (AudioDetails details : arrayList) {
            details.setPermissionGranted(false);
            for (UriPermission permission:permissionList) {
                if ((permission.getUri() == null) || (permission.getUri().equals(details.getAudioUriPermission()))) {
                    details.setPermissionGranted(true);
                    break;
                }
            }
            if (! details.isPermissionGranted()) {
                return false;
            }
        }
        return true;
    }

    public void resetPlayer() {
        mPlay = false;
        mCurrentPlaybackPositionMs = 0;
        mCurrentPlaybackDurationMs = 0;
    }

    public void updateDuration(RecyclerView view, int duration) {
        mCurrentPlaybackDurationMs = duration;
        ViewHolder holder = (ViewHolder) view.findViewHolderForAdapterPosition(mPlayAdapterPosition);
        if (holder != null) {
            if (duration > 0) {
                holder.audioSeekBar.setMax(duration);
                holder.audioSeekBar.setVisibility(View.VISIBLE);
                holder.audioSeekBar.setEnabled(true);
                holder.audioDuration.setText(getTimeString(duration));
                holder.audioDuration.setVisibility(View.VISIBLE);
            } else {
                holder.audioSeekBar.setProgress(0);
                holder.audioSeekBar.setEnabled(false);
                holder.audioSeekBar.setVisibility(View.INVISIBLE);
                holder.audioPosition.setVisibility(View.INVISIBLE);
                holder.audioDuration.setVisibility(View.INVISIBLE);
            }
        }
    }

    public void updatePosition(RecyclerView view, int position) {
        mCurrentPlaybackPositionMs = position;
        ViewHolder holder = (ViewHolder) view.findViewHolderForAdapterPosition(mPlayAdapterPosition);
        if (holder != null) {
            if (!holder.isUserSeeking) {
                holder.audioSeekBar.setProgress(position);
                holder.audioSeekBar.setVisibility(View.VISIBLE);
                holder.audioSeekBar.setEnabled(true);
                holder.audioPosition.setText(getTimeString(position));
                holder.audioPosition.setVisibility(View.VISIBLE);
            }
        }
    }

    public void playerCompletion(RecyclerView view){
        if (mPlay) {
            ViewHolder holder = (ViewHolder) view.findViewHolderForAdapterPosition(mPlayAdapterPosition);
            if (holder != null) {
                holder.audioPlay.setImageResource(R.drawable.ic_play_arrow_white);
                holder.togglePlay = true;
                holder.audioSeekBar.setProgress(0);
                holder.audioSeekBar.setEnabled(false);
                holder.audioPosition.setText(getTimeString(0));
                holder.audioPosition.setVisibility(View.VISIBLE);
            }
            mPlay = false;
            mCurrentPlaybackPositionMs = 0;
            mCurrentPlaybackDurationMs = 0;
        }
    }

    public void hidePreviousPosition(RecyclerView view){
        if (mPlayPreviousAdapterPosition != mPlayAdapterPosition) {
            ViewHolder holder = (ViewHolder) view.findViewHolderForAdapterPosition(mPlayPreviousAdapterPosition);
            if (holder != null) {
                holder.audioSeekBar.setProgress(0);
                holder.audioSeekBar.setEnabled(false);
                holder.audioPosition.setText(getTimeString(0));
                holder.audioPosition.setVisibility(View.VISIBLE);
            }
        }
    }

    public void addItem(AudioDetails audio) {
        int prevSize = arrayList.size();
        arrayList.add(audio);
        notifyItemRangeInserted(prevSize,1);
    }

    public void addItems(ArrayList<AudioDetails> list) {
        int prevSize = arrayList.size();
        arrayList.addAll(list);
        notifyItemRangeInserted(prevSize,arrayList.size() - prevSize);
    }

    public void removeAllItems() {
        int prevSize = arrayList.size();
        arrayList.clear();
        notifyItemRangeRemoved(0, prevSize);
    }

    public void removeItem(Uri uri) {
        int position = 0;
        for (AudioDetails item:arrayList) {
            if (item.getAudioUri().equals(uri)) {
                arrayList.remove(position);
                notifyItemRemoved(position);
                return;
            }
            position++;
        }
    }

    public void removeAllPrimaryItems() {
        int position = 0;
        int primarySize = arrayList.size();

        // found position of first item with primary
        for (AudioDetails item:arrayList) {
            if (item.isVolumePrimary()) {
                break;
            }
            position++;
        }

        // create remove condition (case volume primary)
        // do not remote recorded files from primary (can be removed manually)
        Predicate<AudioDetails> condition = audio -> audio.isVolumePrimary() && ! audio.isRecordedFile();

         if (arrayList.removeIf(condition)) {
             primarySize -= arrayList.size();
             Log.d(TAG, "Remove External items:" + position + " (" + primarySize + ")");
             if (primarySize > 0) {
                 notifyItemRangeRemoved(position, primarySize);
             }
         }
    }

    public void removeAllExternalItems() {
        int position = 0;
        int externalSize = arrayList.size();

        // found position of first item with external
        for (AudioDetails item:arrayList) {
            if (item.isVolumeExternal()) {
                break;
            }
            position++;
        }

        // create remove condition (case volume external)
        Predicate<AudioDetails> condition = AudioDetails::isVolumeExternal;

         if (arrayList.removeIf(condition)) {
             externalSize -= arrayList.size();
             Log.d(TAG, "Remove External items:" + position + " (" + externalSize + ")");
             if (externalSize > 0) {
                 notifyItemRangeRemoved(position, externalSize);
             }
         }
    }

    public interface OnClickListener {
        void onClick(AudioDetails audio, boolean togglePlay);
        void onSeek(AudioDetails audio, int position);
        void onDelete(AudioDetails audio);
    }

    public class ViewHolder extends RecyclerView.ViewHolder implements View.OnClickListener {

        TextView volumeType;
        TextView audioTitle;
        ImageButton audioPlay;
        ImageButton audioDelete;
        SeekBar audioSeekBar;
        TextView audioPosition;
        TextView audioDuration;

        boolean togglePlay = true;
        boolean isUserSeeking = false;

        ViewHolder(View itemView) {
            super(itemView);

            volumeType = itemView.findViewById(R.id.volume_type);
            audioTitle = itemView.findViewById(R.id.audio_title);
            audioPlay = itemView.findViewById(R.id.button_audio_play);
            audioDelete = itemView.findViewById(R.id.button_audio_delete);
            audioSeekBar = itemView.findViewById(R.id.audio_seekbar);
            audioPosition = itemView.findViewById(R.id.current_position);
            audioDuration = itemView.findViewById(R.id.duration);

            audioPlay.setOnClickListener(this);

            audioSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        mCurrentPlaybackPositionMs = progress;
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                    isUserSeeking = true;
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    int adapterPosition = getAbsoluteAdapterPosition();
                    if (adapterPosition != RecyclerView.NO_POSITION && adapterPosition == mPlayAdapterPosition) {
                        AudioDetails audio = arrayList.get(adapterPosition);
                        mCurrentPlaybackPositionMs = seekBar.getProgress();
                        mListener.onSeek(audio, seekBar.getProgress());
                    }
                    isUserSeeking = false;
                }
            });

            audioDelete.setOnClickListener(v -> {
                int adapterPosition = getAbsoluteAdapterPosition();
                if (adapterPosition != RecyclerView.NO_POSITION) {
                    AudioDetails audio = arrayList.get(adapterPosition);
                    mListener.onDelete(audio);
                }
            });
        }

        @Override
        public void onClick(View v) {
            int adapterPosition = getAbsoluteAdapterPosition();
            if (adapterPosition != RecyclerView.NO_POSITION) {
                AudioDetails audio = arrayList.get(adapterPosition);
                if (audio.getAudioUri() != null) {
                    if ((togglePlay) && (!mPlay)) {
                        audioPlay.setImageResource(R.drawable.ic_pause_white);
                        mPlayPreviousAdapterPosition = mPlayAdapterPosition;
                        mPlayAdapterPosition = adapterPosition;
                        mPlay = true;
                        mCurrentPlaybackPositionMs = 0;
                        mCurrentPlaybackDurationMs = 0;
                        mListener.onClick(audio, togglePlay);
                        togglePlay = false;
                    } else if ((!togglePlay) && (mPlay)) {
                        audioPlay.setImageResource(R.drawable.ic_play_arrow_white);
                        mPlay = false;
                        mListener.onClick(audio, togglePlay);
                        togglePlay = true;
                    } else {
                        // just call onClick to display message
                        mListener.onClick(null, false);
                 }
             }
         } else {
             Log.d(TAG, "position is not yet available");
         }
        }
    }

}
