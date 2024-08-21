package de.kernrot.carstats.ui.stats

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import de.kernrot.carstats.databinding.FragmentStatsBinding

class StatsFragment : Fragment() {

    private val statsViewModel: StatsViewModel by activityViewModels()
    private var _binding: FragmentStatsBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentStatsBinding.inflate(inflater, container, false)
        val root: View = binding.root

        val textLeftView: TextView = binding.leftStats
        statsViewModel.leftText.observe(viewLifecycleOwner) {
            textLeftView.text = it
        }

        val textRightView: TextView = binding.rightStats
        statsViewModel.rightText.observe(viewLifecycleOwner) {
            textRightView.text = it
        }

        val textView: TextView = binding.textStats
        statsViewModel.text.observe(viewLifecycleOwner) {
            textView.text = it
        }

        val textTimeView: TextView = binding.timeStats
        statsViewModel.timeText.observe(viewLifecycleOwner) {
            textTimeView.text = it
        }

        val textCarInfoView: TextView = binding.carInfoStats
        statsViewModel.carInfoText.observe(viewLifecycleOwner) {
            textCarInfoView.text = it
        }

        val textCarStatusView: TextView = binding.carStatusStats
        statsViewModel.status2Text.observe(viewLifecycleOwner) {
            textCarStatusView.text = it
        }

        val textSpeedView: TextView = binding.speedStats
        statsViewModel.speedText.observe(viewLifecycleOwner) {
            textSpeedView.text = it
        }

        val textGpsView: TextView = binding.gpsStats
        statsViewModel.gpsText.observe(viewLifecycleOwner) {
            textGpsView.text = it
        }

        val textChargeView: TextView = binding.chargeStats
        statsViewModel.chargeText.observe(viewLifecycleOwner) {
            textChargeView.text = it
        }

        return root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }




}