package com.inkedpdf.domain.cucumber

import io.cucumber.junit.Cucumber
import io.cucumber.junit.CucumberOptions
import org.junit.runner.RunWith

@RunWith(Cucumber::class)
@CucumberOptions(
    features = ["classpath:features"],
    glue = ["com.inkedpdf.domain.cucumber"],
    plugin = ["pretty"],
)
class DomainCucumberTest
