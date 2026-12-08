package com.catalog;

import org.springframework.boot.SpringApplication;

public class TestCatalogBackendApplication {

	public static void main(String[] args) {
		SpringApplication.from(CatalogBackendApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
