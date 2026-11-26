package com.security.graphqlinjection.resolver;

import com.security.graphqlinjection.config.JwtService;
import com.security.graphqlinjection.model.Post;
import com.security.graphqlinjection.model.User;
import com.security.graphqlinjection.repository.UserRepository;
import com.security.graphqlinjection.service.PostService;
import com.security.graphqlinjection.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.method.annotation.*;
import org.springframework.stereotype.Controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Controller
@RequiredArgsConstructor
public class GraphQLResolver {

    private static final String HIDDEN_CATEGORY = "admin";

    private final UserService userService;
    private final PostService postService;
    private final HttpServletRequest request;
    private final JwtService jwtService;
    private final UserRepository userRepository;

    // ---------------------------------------------------------------------
    // Auth helpers
    // ---------------------------------------------------------------------

    /** Vraca validan token iz Authorization headera, ili null ako ga nema / nije validan. */
    private String currentToken() {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            return null;
        }
        String token = authHeader.substring(7);
        return jwtService.validateToken(token) ? token : null;
    }

    /** Zahteva validan token; baca gresku ako nije prisutan. */
    private String requireToken() {
        String token = currentToken();
        if (token == null) {
            throw new RuntimeException("Unauthorized");
        }
        return token;
    }

    private String currentRoleOrNull() {
        String token = currentToken();
        return token != null ? jwtService.getRole(token) : null;
    }

    private boolean isAdmin() {
        return "ADMIN".equals(currentRoleOrNull());
    }

    private void requireAdmin() {
        String token = requireToken();
        if (!"ADMIN".equals(jwtService.getRole(token))) {
            throw new RuntimeException("Forbidden");
        }
    }

    // ---------------------------------------------------------------------
    // Queries
    // ---------------------------------------------------------------------

    @QueryMapping
    public List<User> users() {
        // Samo admin sme da izlista sve korisnike.
        requireAdmin();
        return userService.findAll();
    }

    @QueryMapping
    public User userById(@Argument String id) {
        String token = requireToken();
        User user = userService.findById(parseId(id)).orElse(null);
        if (user == null) {
            return null;
        }
        // Dozvoljeno samo adminu ili samom korisniku (nema IDOR-a).
        boolean admin = "ADMIN".equals(jwtService.getRole(token));
        if (!admin && !user.getUsername().equals(jwtService.getUsername(token))) {
            throw new RuntimeException("Forbidden");
        }
        return user;
    }

    @QueryMapping
    public List<User> searchUsers(@Argument String searchTerm) {
        // Pretraga korisnika zahteva prijavu.
        requireToken();
        return userService.searchUsers(searchTerm);
    }

    @QueryMapping
    public List<Post> posts() {
        boolean admin = isAdmin();
        return postService.findAll().stream()
                .filter(p -> admin || !HIDDEN_CATEGORY.equalsIgnoreCase(p.getCategory()))
                .collect(Collectors.toList());
    }

    @QueryMapping
    public Post postById(@Argument String id) {
        Post post = postService.findById(parseId(id)).orElse(null);
        if (post == null) {
            return null;
        }
        // Poverljivi (admin) postovi se ne vracaju obicnim korisnicima.
        if (HIDDEN_CATEGORY.equalsIgnoreCase(post.getCategory()) && !isAdmin()) {
            return null;
        }
        return post;
    }

    @QueryMapping
    public List<Post> postsByCategory(@Argument String category) {
        if (HIDDEN_CATEGORY.equalsIgnoreCase(category) && !isAdmin()) {
            return List.of();
        }
        return postService.findByCategory(category);
    }

    // ---------------------------------------------------------------------
    // Mutations
    // ---------------------------------------------------------------------

    @MutationMapping
    public User createUser(@Argument Map<String, Object> input) {
        // Registracija je dozvoljena, ali rolu moze da postavi samo admin.
        String requestedRole = (String) input.getOrDefault("role", "USER");
        String role = isAdmin() ? requestedRole : "USER";
        return userService.createUser(
                (String) input.get("username"),
                (String) input.get("email"),
                (String) input.get("password"),
                role
        );
    }

    @MutationMapping
    public User updateUser(@Argument String id, @Argument Map<String, Object> input) {
        String token = requireToken();
        boolean admin = "ADMIN".equals(jwtService.getRole(token));

        User target = userService.findById(parseId(id)).orElse(null);
        if (target == null) {
            return null;
        }
        // Korisnik sme da menja samo svoj nalog; admin sme sve.
        if (!admin && !target.getUsername().equals(jwtService.getUsername(token))) {
            throw new RuntimeException("Forbidden");
        }
        // Samo admin sme da menja rolu (sprecava privilege escalation).
        String newRole = admin ? (String) input.get("role") : null;

        return userService.updateUser(
                parseId(id),
                (String) input.get("username"),
                (String) input.get("email"),
                (String) input.get("password"),
                newRole
        ).orElse(null);
    }

    @MutationMapping
    public Boolean deleteUser(@Argument String id) {
        // Brisanje korisnika je iskljucivo admin operacija.
        requireAdmin();
        return userService.deleteUser(parseId(id));
    }

    @MutationMapping
    public Map<String, Object> login(@Argument String username, @Argument String password) {
        String token = userService.loginAndGetToken(username, password);
        Map<String, Object> payload = new HashMap<>();
        if (token != null) {
            payload.put("token", token);
            payload.put("user", userRepository.findByUsername(username).orElse(null));
        } else {
            payload.put("token", null);
            payload.put("user", null);
        }
        return payload;
    }

    // ---------------------------------------------------------------------
    // Schema mappings
    // ---------------------------------------------------------------------

    @SchemaMapping(typeName = "User", field = "posts")
    public List<Post> userPosts(User user) {
        return user.getPosts();
    }

    @SchemaMapping(typeName = "Post", field = "author")
    public User postAuthor(Post post) {
        return post.getAuthor();
    }

    private Long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException e) {
            throw new RuntimeException("Invalid id");
        }
    }
}
