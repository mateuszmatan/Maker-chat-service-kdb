package com.bbh.itss.makerchat.servicekdb;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(title = "Maker-chat service KDB", version = "v1",
        description = "Data service of Maker-chat for the KDB database"))
public class ServiceKdbApplication {

    public static void main(String[] args) {
        SpringApplication.run(ServiceKdbApplication.class, args);
    }

}
