package com.example.freezer

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox

data class AppUiItem(
    val entry: AppEntry,
    val isSelected: Boolean,
    val isSelectionMode: Boolean
)

class AppAdapter(
    private val onItemClick: (AppEntry) -> Unit,
    private val onItemLongClick: (AppEntry) -> Unit
) : ListAdapter<AppUiItem, AppAdapter.AppViewHolder>(DiffCallback) {

    private val frozenIconFilter = ColorMatrixColorFilter(
        ColorMatrix().apply { setSaturation(0.15f) }
    )

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_app, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val cardRoot: LinearLayout = itemView.findViewById(R.id.cardRoot)
        private val checkSelected: MaterialCheckBox = itemView.findViewById(R.id.checkSelected)
        private val imgAppIcon: ImageView = itemView.findViewById(R.id.imgAppIcon)
        private val txtAppName: TextView = itemView.findViewById(R.id.txtAppName)
        private val txtPackageName: TextView = itemView.findViewById(R.id.txtPackageName)
        private val badgeFrozen: LinearLayout = itemView.findViewById(R.id.badgeFrozen)
        private val badgeFreezeList: TextView = itemView.findViewById(R.id.badgeFreezeList)

        fun bind(item: AppUiItem) {
            val entry = item.entry
            val context = itemView.context

            checkSelected.visibility = if (item.isSelectionMode) View.VISIBLE else View.GONE
            checkSelected.isChecked = item.isSelected

            imgAppIcon.setImageDrawable(entry.icon)
            txtAppName.text = entry.label
            txtPackageName.text = entry.packageName

            if (entry.isFrozen) {
                cardRoot.setBackgroundResource(R.drawable.bg_app_card_frozen)
                imgAppIcon.alpha = 0.45f
                imgAppIcon.colorFilter = frozenIconFilter
                txtAppName.setTextColor(ContextCompat.getColor(context, R.color.text_frozen))
                txtAppName.alpha = 0.72f
                txtPackageName.alpha = 0.65f
                badgeFrozen.visibility = View.VISIBLE
            } else {
                cardRoot.setBackgroundResource(R.drawable.bg_app_card)
                imgAppIcon.alpha = 1.0f
                imgAppIcon.colorFilter = null
                txtAppName.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                txtAppName.alpha = 1.0f
                txtPackageName.alpha = 1.0f
                badgeFrozen.visibility = View.GONE
            }

            badgeFreezeList.visibility = if (entry.isInFreezeList) View.VISIBLE else View.GONE

            cardRoot.setOnClickListener {
                onItemClick(entry)
            }
            cardRoot.setOnLongClickListener {
                onItemLongClick(entry)
                true
            }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<AppUiItem>() {
        override fun areItemsTheSame(oldItem: AppUiItem, newItem: AppUiItem): Boolean {
            return oldItem.entry.packageName == newItem.entry.packageName
        }

        override fun areContentsTheSame(oldItem: AppUiItem, newItem: AppUiItem): Boolean {
            return oldItem.entry.packageName == newItem.entry.packageName &&
                oldItem.entry.label == newItem.entry.label &&
                oldItem.entry.isFrozen == newItem.entry.isFrozen &&
                oldItem.entry.isInFreezeList == newItem.entry.isInFreezeList &&
                oldItem.isSelected == newItem.isSelected &&
                oldItem.isSelectionMode == newItem.isSelectionMode
        }
    }
}
