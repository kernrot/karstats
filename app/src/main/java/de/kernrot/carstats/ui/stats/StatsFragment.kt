package de.kernrot.carstats.ui.stats

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import de.kernrot.carstats.databinding.FragmentHomeBinding

class StatsFragment : Fragment() {

    private val statsViewModel: StatsViewModel by activityViewModels()
    private var _binding: FragmentHomeBinding? = null

    // This property is only valid between onCreateView and
    // onDestroyView.
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        val root: View = binding.root

        val textLeftView: TextView = binding.leftHome
        statsViewModel.leftText.observe(viewLifecycleOwner) {
            textLeftView.text = it
        }

        val textRightView: TextView = binding.rightHome
        statsViewModel.rightText.observe(viewLifecycleOwner) {
            textRightView.text = it
        }

        val textView: TextView = binding.textHome
        statsViewModel.text.observe(viewLifecycleOwner) {
            textView.text = it
        }

        val textTimeView: TextView = binding.timeHome
        statsViewModel.timeText.observe(viewLifecycleOwner) {
            textTimeView.text = it
        }

        val textCarInfoView: TextView = binding.carInfoHome
        statsViewModel.carInfoText.observe(viewLifecycleOwner) {
            textCarInfoView.text = it
        }

        val textCarStatusView: TextView = binding.carStatusHome
        statsViewModel.status2Text.observe(viewLifecycleOwner) {
            textCarStatusView.text = it
        }

        val textSpeedView: TextView = binding.speedHome
        statsViewModel.speedText.observe(viewLifecycleOwner) {
            textSpeedView.text = it
        }

        val textGpsView: TextView = binding.gpsHome
        statsViewModel.gpsText.observe(viewLifecycleOwner) {
            textGpsView.text = it
        }

        val textChargeView: TextView = binding.chargeHome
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