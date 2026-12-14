package com.example

import com.example.ui.components.GITHUB_REPOSITORY_URL
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun aboutBuildVersionAndGithubUrl_matchSpecification() {
    assertEquals("9.6.7", BuildConfig.VERSION_NAME)
    assertEquals("https://github.com/onu01/OnuOne-Nuclear-player", GITHUB_REPOSITORY_URL)
  }
}
