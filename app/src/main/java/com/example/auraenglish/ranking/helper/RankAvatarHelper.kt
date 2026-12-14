package com.example.auraenglish.ranking.helper

import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import com.example.auraenglish.ranking.data.RankEntry

/** Avatar từ users.avatarUrl; không có thì hiện initials. */
object RankAvatarHelper {

    fun bind(view: TextView, entry: RankEntry, textColorRes: Int? = null) {
        val size = view.layoutParams?.width?.takeIf { it > 0 } ?: view.width.takeIf { it > 0 } ?: 120
        tintFallback(view, entry.avatarColorRes)
        if (textColorRes != null) {
            view.setTextColor(ContextCompat.getColor(view.context, textColorRes))
        }
        val url = entry.avatarUrl
        if (url.isNullOrBlank()) {
            view.text = entry.initials
            Glide.with(view).clear(view)
            return
        }
        view.text = ""
        Glide.with(view)
            .load(url)
            .circleCrop()
            .into(object : CustomTarget<Drawable>(size, size) {
                override fun onResourceReady(
                    resource: Drawable,
                    transition: Transition<in Drawable>?
                ) {
                    view.background = resource
                    view.text = ""
                }

                override fun onLoadCleared(placeholder: Drawable?) {
                    tintFallback(view, entry.avatarColorRes)
                    view.text = entry.initials
                }

                override fun onLoadFailed(errorDrawable: Drawable?) {
                    tintFallback(view, entry.avatarColorRes)
                    view.text = entry.initials
                }
            })
    }

    fun bindOrClear(
        view: TextView,
        entry: RankEntry?,
        fallbackColorRes: Int,
        textColorRes: Int? = null
    ) {
        if (entry == null) {
            Glide.with(view).clear(view)
            tintFallback(view, fallbackColorRes)
            view.text = "—"
            return
        }
        bind(view, entry, textColorRes)
    }

    private fun tintFallback(view: TextView, colorRes: Int) {
        view.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(view.context, colorRes))
        }
    }
}
