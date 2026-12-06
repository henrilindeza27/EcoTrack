package pt.ubi.di.pdm.ecotrack

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import pt.ubi.di.pdm.ecotrack.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.main) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        val container = (application as EcoTrackApp).container
        val navController =
            (supportFragmentManager.findFragmentById(R.id.nav_host) as NavHostFragment).navController
        // Sem sessão começa nas boas-vindas; com sessão no Início, com ou sem rede.
        navController.graph = navController.navInflater.inflate(R.navigation.nav_graph).apply {
            setStartDestination(
                if (container.authRepository.session.value == null) R.id.boasVindasFragment else R.id.inicioFragment,
            )
        }
        binding.bottomNav.setupWithNavController(navController)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.bottomNav.isVisible = destination.id in WITH_BOTTOM_NAV
            // Ecrãs que vivem dentro de um separador mantêm esse separador marcado, como nos mockups.
            TAB_OF[destination.id]?.let { binding.bottomNav.menu.findItem(it)?.isChecked = true }
        }

        // Ao abrir a app: envia o que ficou pendente e atualiza os dados do servidor.
        if (savedInstanceState == null) container.syncScheduler.requestSync()
    }

    private companion object {
        /** Ecrãs que mostram a barra inferior nos mockups; os restantes têm seta de voltar. */
        val WITH_BOTTOM_NAV = setOf(
            R.id.inicioFragment, R.id.impactoFragment, R.id.conquistasFragment, R.id.perfilFragment,
            R.id.historicoFragment, R.id.descobrirFragment, R.id.comunidadeFragment,
        )
        val TAB_OF = mapOf(
            R.id.historicoFragment to R.id.impactoFragment,
            R.id.descobrirFragment to R.id.inicioFragment,
            R.id.comunidadeFragment to R.id.conquistasFragment,
        )
    }
}
