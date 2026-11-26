package com.itau.servico_investimentos;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
public class ServicoInvestimentosApplication {

	public static void main(String[] args) {
		SpringApplication.run(ServicoInvestimentosApplication.class, args);
	}
	// Relógio da aplicação. Fica num bean (em vez de Instant.now() espalhado)
	// para os testes poderem trocar o tempo por um relógio controlado.
	@Bean
	Clock relogio() {
		return Clock.systemUTC();
	}

}
