package ge.mate.studai_backend.service.impl;

import ge.mate.studai_backend.domain.*;
import ge.mate.studai_backend.dto.request.QuizGenerateRequest;
import ge.mate.studai_backend.dto.request.SubmitQuizRequest;
import ge.mate.studai_backend.dto.response.QuestionResponse;
import ge.mate.studai_backend.dto.response.QuizResponse;
import ge.mate.studai_backend.dto.response.QuizResultResponse;
import ge.mate.studai_backend.repository.*;
import ge.mate.studai_backend.service.AIService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.OngoingStubbing;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
@ExtendWith(MockitoExtension.class)
public class QuizServiceImplTest {

    @Mock
    private QuizRepository quizRepository;
    @Mock
    private MaterialRepository materialRepository;
    @Mock
    private AIService aiService;
    @Mock
    private UserRepository userRepository;
    @Mock
    private QuizAttemptRepository attemptRepository;

    @InjectMocks
    private QuizServiceImpl quizServiceImpl;

    @Test
    void shouldGradeQuizAndCalculateScorePercentage() {
        Long quizId = 10L;
        mockAuthenticatedUser("student@exmaple.com",1L);

        Question q1 = new Question();
        q1.setId(101L);
        q1.setCorrectAnswer("A");

        Question q2 = new Question();
        q2.setId(102L);
        q2.setCorrectAnswer("C");

        Quiz quiz = new Quiz();
        quiz.setId(quizId);
        quiz.setQuestions(List.of(q1, q2));

        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        SubmitQuizRequest submitQuizRequest = new SubmitQuizRequest();
        submitQuizRequest.setAnswers(Map.of(101L, "A", 102L, "B"));

        QuizResultResponse result= quizServiceImpl.gradeQuiz(quizId, submitQuizRequest);

        assertEquals(2, result.getTotalQuestions());
        assertEquals(1, result.getCorrectAnswers());
        assertEquals(50.0, result.getScorePercentage());
        assertTrue(result.getDetails().get(101L));
        assertFalse(result.getDetails().get(102L));
        verify(attemptRepository, times(1)).save(any(QuizAttempt.class));

    }

    @Test
    void shouldThrowWhenGeneratingQuizWithoutMaterialIdOrContent(){
        QuizGenerateRequest quizGenerateRequest = new QuizGenerateRequest();

        RuntimeException exception = assertThrows(
                RuntimeException.class,
                ()-> quizServiceImpl.generateAndSaveQuiz(quizGenerateRequest)
        );

        assertEquals("Either materialId or materialContent must be provided", exception.getMessage());
        verifyNoInteractions(aiService, quizRepository, attemptRepository);
    }



    @Test
    void deleteQuizSuccessfully(){
        Long quizId = 11L;
        Long userId = 1L;
        String email = "mate@example.com";

        User user = new User();
        user.setId(userId);
        user.setEmail(email);

        Quiz quiz = new Quiz();
        quiz.setId(quizId);
        quiz.setUser(user);


        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(email);
        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getAuthentication()).thenReturn(authentication);

        SecurityContextHolder.setContext(securityContext);

        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        quizServiceImpl.deleteQuiz(quizId);

        verify(attemptRepository, times(1)).deleteByQuizId(quizId);
        verify(quizRepository, times(1)).delete(quiz);

        SecurityContextHolder.clearContext();
    }

    @Test
    void deleteQuizFailed(){
        Long quizId = 11L;
        String requesterEmail = "other@example.com";

        User owner = new User();
        owner.setId(2L);
        owner.setEmail("owner@example.com");

        User requester = new User();
        requester.setId(1L);
        requester.setEmail(requesterEmail);

        Quiz quiz = new Quiz();
        quiz.setId(quizId);
        quiz.setUser(owner);

        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(requesterEmail);
        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getAuthentication()).thenReturn(authentication);
        SecurityContextHolder.setContext(securityContext);


        when(userRepository.findByEmail(requesterEmail)).thenReturn(Optional.of(requester));
        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> quizServiceImpl.deleteQuiz(quizId)
        );

        assertEquals("Access Denied: not your quiz", ex.getMessage());
        verify(quizRepository, times(1)).findById(quizId);
        verify(attemptRepository, never()).deleteByQuizId(any());
        verify(quizRepository, never()).delete(any());

        SecurityContextHolder.clearContext();
    }


    @Test
    void shouldThrowWhenQuizToDeleteNotFound(){
        Long quizId = 1L;

        when(quizRepository.findById(quizId)).thenReturn(Optional.empty());

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                ()->quizServiceImpl.deleteQuiz(quizId)
        );

        assertEquals("Quiz not found with id: "+quizId, ex.getMessage());
        verify(quizRepository, times(1)).findById(quizId);
        verify(attemptRepository, never()).deleteByQuizId(any());
        verify(quizRepository, never()).delete(any());
    }

    @Test
    void shouldGenerateAndSaveQuiz(){
        Long materialId = 1L;
        mockAuthenticatedUser("student@example.com", 1L);

        Material material = new Material();
        material.setId(materialId);
        material.setTitle("Material title");
        material.setContent("Spring Boot and JUnit 5 content");

        when(materialRepository.findById(materialId)).thenReturn(Optional.of(material));

        QuestionResponse qDto = new QuestionResponse();
        qDto.setQuestion("What is JUnit 5?");
        qDto.setOptions(List.of("Testing framework", "Database", "Web server", "Build tool"));
        qDto.setCorrectAnswer("Testing framework");
        qDto.setExplanation("JUnit 5 is a testing framework for Java.");

        when(aiService.generateQuizQuestions(
                "Spring Boot and JUnit 5 content",
                "Java",
                3,
                "easy"
        )).thenReturn(List.of(qDto));

        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
            Quiz quizToSave = invocation.getArgument(0);
            quizToSave.setId(50L);
            return quizToSave;
        });

        QuizGenerateRequest request = new QuizGenerateRequest();
        request.setMaterialId(materialId);
        request.setSubject("Java");
        request.setQuestionCount(3);
        request.setDifficulty("easy");

        QuizResponse response = quizServiceImpl.generateAndSaveQuiz(request);

        assertNotNull(response);
        assertEquals(50L, response.getId());
        assertEquals("Quiz for: Material title", response.getTitle());
        assertEquals(1, response.getQuestions().size());
        assertEquals("What is JUnit 5?", response.getQuestions().get(0).getQuestion());

        verify(materialRepository, times(1)).findById(materialId);
        verify(aiService, times(1)).generateQuizQuestions(
                "Spring Boot and JUnit 5 content",
                "Java",
                3,
                "easy"
        );
        verify(quizRepository, times(1)).save(any(Quiz.class));
    }


    @Test
    void shouldGenerateAndSaveQuizFromMaterialContentWithDefaults() {
        mockAuthenticatedUser("student@example.com", 1L);

        QuestionResponse qDto = new QuestionResponse();
        qDto.setQuestion("What does SecurityContextHolder store?");
        qDto.setOptions(List.of("Authentication", "EntityManager", "JdbcTemplate", "ObjectMapper"));
        qDto.setCorrectAnswer("Authentication");
        qDto.setExplanation("It holds the security context for the current execution thread.");

        when(aiService.generateQuizQuestions(
                "Raw study notes about Spring Security",
                "Spring Security",
                5,
                "medium"
        )).thenReturn(List.of(qDto));

        when(quizRepository.save(any(Quiz.class))).thenAnswer(invocation -> {
            Quiz quizToSave = invocation.getArgument(0);
            quizToSave.setId(77L);
            return quizToSave;
        });

        QuizGenerateRequest request = new QuizGenerateRequest();
        request.setMaterialContent("Raw study notes about Spring Security");
        request.setSubject("Spring Security");

        QuizResponse response = quizServiceImpl.generateAndSaveQuiz(request);

        assertNotNull(response);
        assertEquals(77L, response.getId());
        assertEquals("Spring Security", response.getTitle());
        assertEquals(1, response.getQuestions().size());

        verifyNoInteractions(materialRepository);
        verify(aiService, times(1)).generateQuizQuestions(
                "Raw study notes about Spring Security",
                "Spring Security",
                5,
                "medium"
        );
        verify(quizRepository, times(1)).save(any(Quiz.class));
    }

    @Test
    void shouldThrowWhenMaterialIdNotFoundDuringQuizGeneration() {
        Long missingMaterialId = 999L;
        when(materialRepository.findById(missingMaterialId)).thenReturn(Optional.empty());

        QuizGenerateRequest request = new QuizGenerateRequest();
        request.setMaterialId(missingMaterialId);

        RuntimeException ex = assertThrows(
                RuntimeException.class,
                () -> quizServiceImpl.generateAndSaveQuiz(request)
        );

        assertEquals("Material not found with id: " + missingMaterialId, ex.getMessage());
        verify(materialRepository, times(1)).findById(missingMaterialId);
        verifyNoInteractions(aiService, quizRepository, attemptRepository);
    }


    @Test
    void shouldReturnQuizByIdWithMappedQuestions() {
        Long quizId = 20L;

        Question question = new Question();
        question.setId(201L);
        question.setQuestion("What is Spring Data JPA?");
        question.setOptions(List.of("Data access abstraction", "HTTP client", "Template engine", "Build plugin"));
        question.setCorrectAnswer("Data access abstraction");
        question.setExplanation("It simplifies repository implementation over JPA.");

        Quiz quiz = new Quiz();
        quiz.setId(quizId);
        quiz.setTitle("Spring Data JPA Quiz");
        quiz.setQuestions(List.of(question));

        when(quizRepository.findById(quizId)).thenReturn(Optional.of(quiz));

        QuizResponse response = quizServiceImpl.getQuizById(quizId);

        assertNotNull(response);
        assertEquals(quizId, response.getId());
        assertEquals("Spring Data JPA Quiz", response.getTitle());
        assertEquals(1, response.getQuestions().size());

        QuestionResponse mappedQuestion = response.getQuestions().get(0);
        assertEquals(201L, mappedQuestion.getId());
        assertEquals("What is Spring Data JPA?", mappedQuestion.getQuestion());
        assertEquals(List.of("Data access abstraction", "HTTP client", "Template engine", "Build plugin"), mappedQuestion.getOptions());
        assertEquals("Data access abstraction", mappedQuestion.getCorrectAnswer());
        assertEquals("It simplifies repository implementation over JPA.", mappedQuestion.getExplanation());

        verify(quizRepository, times(1)).findById(quizId);
    }


    @Test
    void shouldNotReturnQuizById(){
        Long quizId = 21L;


        RuntimeException exception = assertThrows(
                RuntimeException.class,
                () -> quizServiceImpl.getQuizById(quizId)
        );

        assertEquals("Quiz not found with id: " + quizId, exception.getMessage());
        verify(quizRepository, times(1)).findById(quizId);
    }


    @Test
    void shouldReturnAllQuizzesForCurrentUser() {
        Long userId = 1L;
        mockAuthenticatedUser("student@example.com", userId);

        Question question = new Question();
        question.setId(301L);
        question.setQuestion("What is a Spring Bean?");
        question.setOptions(List.of("Object managed by Spring IoC", "SQL view", "Thread pool", "HTTP header"));
        question.setCorrectAnswer("Object managed by Spring IoC");
        question.setExplanation("Spring creates, configures, and manages bean lifecycles.");

        Quiz quiz = new Quiz();
        quiz.setId(30L);
        quiz.setTitle("Spring Core Quiz");
        quiz.setQuestions(List.of(question));

        when(quizRepository.findByUserId(userId)).thenReturn(List.of(quiz));

        List<QuizResponse> responses = quizServiceImpl.getAllQuizzes();

        assertNotNull(responses);
        assertEquals(1, responses.size());
        assertEquals(30L, responses.get(0).getId());
        assertEquals("Spring Core Quiz", responses.get(0).getTitle());
        assertEquals(1, responses.get(0).getQuestions().size());
        assertEquals("What is a Spring Bean?", responses.get(0).getQuestions().get(0).getQuestion());

        verify(quizRepository, times(1)).findByUserId(userId);
    }




    private void mockAuthenticatedUser(String email, Long userId) {
        Authentication authentication = mock(Authentication.class);
        when(authentication.getName()).thenReturn(email);

        SecurityContext securityContext = mock(SecurityContext.class);
        when(securityContext.getAuthentication()).thenReturn(authentication);

        SecurityContextHolder.setContext(securityContext);

        User user = new User();
        user.setId(userId);
        user.setEmail(email);
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(user));


    }



}
