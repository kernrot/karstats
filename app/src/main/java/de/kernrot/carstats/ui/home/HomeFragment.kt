package de.kernrot.carstats.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import de.kernrot.carstats.databinding.FragmentHomeBinding

class HomeFragment : Fragment() {

    private val homeViewModel: HomeViewModel by activityViewModels()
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
        homeViewModel.leftText.observe(viewLifecycleOwner) {
            textLeftView.text = it
        }

        val textRightView: TextView = binding.rightHome
        homeViewModel.rightText.observe(viewLifecycleOwner) {
            textRightView.text = it
        }

        val textView: TextView = binding.textHome
        homeViewModel.text.observe(viewLifecycleOwner) {
            textView.text = it
        }

        val textTimeView: TextView = binding.timeHome
        homeViewModel.timeText.observe(viewLifecycleOwner) {
            textTimeView.text = it
        }

        val textStatus1View: TextView = binding.status1Home
        homeViewModel.status1Text.observe(viewLifecycleOwner) {
            textStatus1View.text = it
        }

        val textStatus2View: TextView = binding.status2Home
        homeViewModel.status2Text.observe(viewLifecycleOwner) {
            textStatus2View.text = it
        }

        val textSpeedView: TextView = binding.speedHome
        homeViewModel.speedText.observe(viewLifecycleOwner) {
            textSpeedView.text = it
        }

        val textChargeView: TextView = binding.chargeHome
        homeViewModel.chargeText.observe(viewLifecycleOwner) {
            textChargeView.text = it
        }

        return root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }




}