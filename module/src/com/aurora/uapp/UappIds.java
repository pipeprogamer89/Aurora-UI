package com.aurora.uapp;

import android.content.Context;
import android.content.res.Resources;

/** Resolves UAPP resource ids by name so the module survives minor UAPP resource renumbering. */
public class UappIds {
    public static final String PKG = "com.extreamsd.usbaudioplayerpro";
    public int topRelLayout, toolbar, fragment_container, bottom_navigation, coordinatorLayout, drawer_layout, navigation;
    public int mini_player_fragment_container, mini_player_fragment, mini_player_progress, controls_container, rel_layout;
    public int album_art, big_album_art, lyricsContainer, lyricsView, buttonsLayout;
    public int addToPlayListButton, ratingButton, lyricsButton, menuButton;
    public int content, title, subtitle, subtitle2, artist, content2, text1, text2, text3, shopping_cart;
    public int seekBar, currentTime, duration, transport_controls, repeat, prev, play_pause, next, shuffle;
    public int frequencyLayout, frequencyLayoutCSF, frequency1, frequency2, logo, state, bitperfectImageView, hiresAudio, hiresAudioImageView;
    public int homeImageButton, queueImageButton, searchImageButton, volumeImageButton, settingsImageButton;
    public int listViewForBiggerThumb, listView, titleLine, line1, line2, line3, popup_menu, icon, frameLayout, checkboxIcon, alphabetView;
    public int tab_layout, titleTextView, viewAllTextView, viewAllAlbumsTextView, viewpager, fiveTracks;
    public int mini_content, mini_title, mini_artist, mini_frequency1, mini_frequency2, mini_play_pause;

    public static UappIds resolve(Resources res) {
        UappIds ids = new UappIds();
        ids.topRelLayout = id(res, "topRelLayout");
        ids.toolbar = id(res, "toolbar");
        ids.fragment_container = id(res, "fragment_container");
        ids.bottom_navigation = id(res, "bottom_navigation");
        ids.coordinatorLayout = id(res, "coordinatorLayout");
        ids.drawer_layout = id(res, "drawer_layout");
        ids.navigation = id(res, "navigation");
        ids.mini_player_fragment_container = id(res, "mini_player_fragment_container");
        ids.mini_player_fragment = id(res, "mini_player_fragment");
        ids.mini_player_progress = id(res, "mini_player_progress");
        ids.controls_container = id(res, "controls_container");
        ids.rel_layout = id(res, "rel_layout");
        ids.album_art = id(res, "album_art");
        ids.big_album_art = id(res, "big_album_art");
        ids.lyricsContainer = id(res, "lyricsContainer");
        ids.lyricsView = id(res, "lyricsView");
        ids.buttonsLayout = id(res, "buttonsLayout");
        ids.addToPlayListButton = id(res, "addToPlayListButton");
        ids.ratingButton = id(res, "ratingButton");
        ids.lyricsButton = id(res, "lyricsButton");
        ids.menuButton = id(res, "menuButton");
        ids.content = id(res, "content");
        ids.title = id(res, "title");
        ids.subtitle = id(res, "subtitle");
        ids.subtitle2 = id(res, "subtitle2");
        ids.artist = id(res, "artist");
        ids.content2 = id(res, "content2");
        ids.text1 = id(res, "text1");
        ids.text2 = id(res, "text2");
        ids.text3 = id(res, "text3");
        ids.shopping_cart = id(res, "shopping_cart");
        ids.seekBar = id(res, "seekBar");
        ids.currentTime = id(res, "currentTime");
        ids.duration = id(res, "duration");
        ids.transport_controls = id(res, "transport_controls");
        ids.repeat = id(res, "repeat");
        ids.prev = id(res, "prev");
        ids.play_pause = id(res, "play_pause");
        ids.next = id(res, "next");
        ids.shuffle = id(res, "shuffle");
        ids.frequencyLayout = id(res, "frequencyLayout");
        ids.frequencyLayoutCSF = id(res, "frequencyLayoutCSF");
        ids.frequency1 = id(res, "frequency1");
        ids.frequency2 = id(res, "frequency2");
        ids.logo = id(res, "logo");
        ids.state = id(res, "state");
        ids.bitperfectImageView = id(res, "bitperfectImageView");
        ids.hiresAudio = id(res, "hiresAudio");
        ids.hiresAudioImageView = id(res, "hiresAudioImageView");
        ids.homeImageButton = id(res, "homeImageButton");
        ids.queueImageButton = id(res, "queueImageButton");
        ids.searchImageButton = id(res, "searchImageButton");
        ids.volumeImageButton = id(res, "volumeImageButton");
        ids.settingsImageButton = id(res, "settingsImageButton");
        ids.listViewForBiggerThumb = id(res, "listViewForBiggerThumb");
        ids.listView = id(res, "listView");
        ids.titleLine = id(res, "titleLine");
        ids.line1 = id(res, "line1");
        ids.line2 = id(res, "line2");
        ids.line3 = id(res, "line3");
        ids.popup_menu = id(res, "popup_menu");
        ids.icon = id(res, "icon");
        ids.frameLayout = id(res, "frameLayout");
        ids.checkboxIcon = id(res, "checkboxIcon");
        ids.alphabetView = id(res, "alphabetView");
        ids.tab_layout = id(res, "tab_layout");
        ids.titleTextView = id(res, "titleTextView");
        ids.viewAllTextView = id(res, "viewAllTextView");
        ids.viewAllAlbumsTextView = id(res, "viewAllAlbumsTextView");
        ids.viewpager = id(res, "viewpager");
        ids.fiveTracks = id(res, "fiveTracks");
        return ids;
    }

    private static int id(Resources res, String name) {
        try {
            return res.getIdentifier(name, "id", PKG);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static int dp(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }
}
