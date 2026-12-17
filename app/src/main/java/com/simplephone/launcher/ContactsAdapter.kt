package com.simplephone.launcher

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.net.Uri
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

data class SimpleContact(
    val id: String,
    val name: String,
    val number: String,
    val photoUri: String?
)

class ContactsAdapter(
    private val onContactTriggered: (SimpleContact) -> Unit
) : RecyclerView.Adapter<ContactsAdapter.ContactViewHolder>() {

    companion object {
        const val MODE_CONFIRM = 0
        const val MODE_HOLD = 1
        const val MODE_INSTANT = 2
    }

    private val items = mutableListOf<SimpleContact>()
    private var callMode: Int = MODE_CONFIRM

    fun setCallMode(mode: Int) {
        if (callMode != mode) {
            callMode = mode
            notifyDataSetChanged()
        }
    }

    fun submitList(newItems: List<SimpleContact>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ContactViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_contact, parent, false)
        return ContactViewHolder(view)
    }

    override fun onBindViewHolder(holder: ContactViewHolder, position: Int) {
        holder.bind(items[position], callMode, onContactTriggered)
    }

    override fun getItemCount(): Int = items.size

    class ContactViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvInitials: TextView = itemView.findViewById(R.id.tvInitials)
        private val ivPhoto: ImageView = itemView.findViewById(R.id.ivPhoto)
        private val tvName: TextView = itemView.findViewById(R.id.tvContactName)
        private val tvNumber: TextView = itemView.findViewById(R.id.tvContactNumber)
        private val viewHoldProgress: View = itemView.findViewById(R.id.viewHoldProgress)
        private var holdAnimator: ObjectAnimator? = null
        private var holdCancelled = false

        @SuppressLint("ClickableViewAccessibility")
        fun bind(contact: SimpleContact, mode: Int, onTrigger: (SimpleContact) -> Unit) {
            cancelHold()
            tvName.text = contact.name
            tvNumber.text = contact.number

            val initial = contact.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            tvInitials.text = initial

            if (!contact.photoUri.isNullOrBlank()) {
                try {
                    ivPhoto.setImageURI(Uri.parse(contact.photoUri))
                    ivPhoto.visibility = View.VISIBLE
                    tvInitials.visibility = View.GONE
                } catch (_: Exception) {
                    ivPhoto.visibility = View.GONE
                    tvInitials.visibility = View.VISIBLE
                }
            } else {
                ivPhoto.visibility = View.GONE
                tvInitials.visibility = View.VISIBLE
            }

            if (mode == MODE_HOLD) {
                itemView.setOnClickListener(null)
                itemView.setOnTouchListener { v, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            startHold(v, contact, onTrigger)
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            cancelHold()
                            true
                        }
                        else -> false
                    }
                }
            } else {
                itemView.setOnTouchListener(null)
                itemView.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onTrigger(contact)
                }
            }
        }

        private fun startHold(v: View, contact: SimpleContact, onTrigger: (SimpleContact) -> Unit) {
            cancelHold()
            holdCancelled = false
            viewHoldProgress.visibility = View.VISIBLE
            viewHoldProgress.pivotX = 0f
            viewHoldProgress.scaleX = 0f
            holdAnimator = ObjectAnimator.ofFloat(viewHoldProgress, View.SCALE_X, 0f, 1f).apply {
                duration = 950L
                interpolator = LinearInterpolator()
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (!holdCancelled) {
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            viewHoldProgress.visibility = View.INVISIBLE
                            viewHoldProgress.scaleX = 0f
                            onTrigger(contact)
                        }
                    }
                })
                start()
            }
        }

        private fun cancelHold() {
            holdCancelled = true
            holdAnimator?.cancel()
            holdAnimator = null
            viewHoldProgress.visibility = View.INVISIBLE
            viewHoldProgress.scaleX = 0f
        }
    }
}
