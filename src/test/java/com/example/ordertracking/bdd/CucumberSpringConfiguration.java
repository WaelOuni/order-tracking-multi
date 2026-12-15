package com.example.ordertracking.bdd;

import com.example.ordertracking.adapter.in.rest.OrderRestMapper;
import com.example.ordertracking.adapter.in.rest.OrderTrackingController;
import com.example.ordertracking.application.service.OrderTrackingService;
import com.example.ordertracking.config.SecurityConfig;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.annotation.Import;

// Le client traverse les filtres HTTP et le vrai service métier. Seule la persistance
// est remplacée, afin d'exécuter les scénarios sans lancer MongoDB ou Kafka.
@CucumberContextConfiguration
@WebFluxTest(controllers = OrderTrackingController.class, properties = {
        "app.security.user.name=scenario",
        "app.security.user.password=scenario-test"
})
@Import({SecurityConfig.class, OrderRestMapper.class, OrderTrackingService.class, InMemoryOrderTrackingTestConfig.class})
public class CucumberSpringConfiguration {
}
