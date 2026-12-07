package de.kernrot.carstats.ui.details

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import de.kernrot.carstats.R
import de.kernrot.carstats.databinding.FragmentDetailsBinding
import kotlin.math.roundToInt

class DetailsFragment : Fragment() {

    private val detailsViewModel: DetailsViewModel by activityViewModels()
    private var _binding: FragmentDetailsBinding? = null

    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentDetailsBinding.inflate(inflater, container, false)
        val root: View = binding.root

        detailsViewModel.initPreferences(requireContext().applicationContext)

        binding.buttonOpenGyro.setOnClickListener {
            findNavController().navigate(R.id.nav_gyro)
        }

        binding.buttonToggleSort.setOnClickListener {
            detailsViewModel.toggleSortMode()
        }

        detailsViewModel.uiState.observe(viewLifecycleOwner) { state ->
            renderState(inflater, state)
        }

        return root
    }

    private fun renderState(inflater: LayoutInflater, state: DetailsUiState) {
        binding.textDetailsMeta.text = "${state.totalCount} Werte · ${state.timestamp}"

        val container = binding.detailsGroupsContainer
        container.removeAllViews()

        val context = requireContext()
        val greenBase = ContextCompat.getColor(context, R.color.sensor_active_green)
        val cornerRadiusPx = 6f * resources.displayMetrics.density

        val sortButton = binding.buttonToggleSort
        if (state.sortMode == DetailsSortMode.FASTEST_FIRST) {
            val accent = ContextCompat.getColor(context, R.color.accent_primary)
            val onAccent = ContextCompat.getColor(context, R.color.on_accent)
            sortButton.text = "Schnellste"
            sortButton.backgroundTintList = ColorStateList.valueOf(accent)
            sortButton.setTextColor(onAccent)
            sortButton.strokeColor = ColorStateList.valueOf(accent)
        } else {
            val surface = ContextCompat.getColor(context, R.color.bg_surface)
            val textPrimary = ContextCompat.getColor(context, R.color.text_primary)
            val border = ContextCompat.getColor(context, R.color.border_subtle)
            sortButton.text = "Gruppiert"
            sortButton.backgroundTintList = ColorStateList.valueOf(surface)
            sortButton.setTextColor(textPrimary)
            sortButton.strokeColor = ColorStateList.valueOf(border)
        }

        if (state.groups.isEmpty()) {
            val emptyView = TextView(context).apply {
                text = "Keine lesbaren Fahrzeugdaten oder Sensoren verfügbar."
                setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
                textSize = 15f
                setPadding(8, 24, 8, 24)
            }
            container.addView(emptyView)
            return
        }

        for (group in state.groups) {
            val groupView = inflater.inflate(R.layout.item_detail_group, container, false)
            groupView.findViewById<TextView>(R.id.text_group_title).text = group.title
            groupView.findViewById<TextView>(R.id.text_group_count).text = group.subtitle

            val itemsContainer = groupView.findViewById<LinearLayout>(R.id.group_items_container)
            group.items.forEachIndexed { index, item ->
                val rowView = inflater.inflate(R.layout.item_detail_row, itemsContainer, false)
                rowView.findViewById<TextView>(R.id.text_row_label).text = item.label
                rowView.findViewById<TextView>(R.id.text_row_value).text = item.value

                val metaView = rowView.findViewById<TextView>(R.id.text_row_meta)
                if (item.meta.isNotEmpty()) {
                    metaView.text = item.meta
                    metaView.visibility = View.VISIBLE
                } else {
                    metaView.visibility = View.GONE
                }

                val rowContent = rowView.findViewById<LinearLayout>(R.id.row_content_container)
                rowContent.alpha = if (item.disabled) 0.45f else 1.0f
                rowContent.setOnClickListener {
                    detailsViewModel.toggleSensorEnabled(item.key)
                }

                if (!item.disabled && item.greenIntensity > 0.01f) {
                    val alpha = (item.greenIntensity * 140f).roundToInt().coerceIn(0, 140)
                    val tintedColor = Color.argb(
                        alpha,
                        Color.red(greenBase),
                        Color.green(greenBase),
                        Color.blue(greenBase),
                    )
                    rowContent.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = cornerRadiusPx
                        setColor(tintedColor)
                    }
                } else {
                    rowContent.background = null
                }

                val sparkline = rowView.findViewById<SensorSparklineView>(R.id.sparkline_row)
                if (!item.disabled && item.history.size >= 2) {
                    sparkline.visibility = View.VISIBLE
                    sparkline.setSamples(item.history)
                } else {
                    sparkline.visibility = View.GONE
                }

                val divider = rowView.findViewById<View>(R.id.divider_row)
                divider.visibility = if (index == group.items.lastIndex) View.GONE else View.VISIBLE

                itemsContainer.addView(rowView)
            }

            container.addView(groupView)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
